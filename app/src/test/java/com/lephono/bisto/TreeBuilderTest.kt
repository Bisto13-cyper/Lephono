package com.lephono.bisto

import com.lephono.bisto.core.FamilyTree
import com.lephono.bisto.core.TreeBuilder
import com.lephono.bisto.data.TreeStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch B: general Tree Builder model, enforcement, layout, migration. */
class TreeBuilderTest {

    private fun node(
        id: String, key: String = "key-$id", name: String = id,
        relation: String = "child"
    ) = TreeBuilder.Node(id, key, name, "0100$id", relation)

    private fun ok(result: TreeBuilder.Result): TreeBuilder.Workspace {
        assertTrue(result is TreeBuilder.Result.Ok)
        return (result as TreeBuilder.Result.Ok).workspace
    }

    private fun failed(result: TreeBuilder.Result): TreeBuilder.Problem {
        assertTrue(result is TreeBuilder.Result.Failed)
        return (result as TreeBuilder.Result.Failed).problem
    }

    private fun workspaceWithTree(): TreeBuilder.Workspace = ok(
        TreeBuilder.createTree(
            TreeBuilder.Workspace(), "t1", "Family",
            node("root", key = "me", name = "Me", relation = TreeBuilder.SELF)
        )
    )

    private fun add(
        ws: TreeBuilder.Workspace, anchor: String,
        slot: TreeBuilder.Slot, node: TreeBuilder.Node, treeId: String = "t1"
    ): TreeBuilder.Result = TreeBuilder.addNode(ws, treeId, anchor, slot, node)

    @Test
    fun multipleNamedTreesPrevNextWrap() {
        var ws = workspaceWithTree()
        ws = ok(
            TreeBuilder.createTree(
                ws, "t2", "Work",
                node("boss", relation = TreeBuilder.SELF)
            )
        )
        ws = ok(
            TreeBuilder.createTree(
                ws, "t3", "Club",
                node("me3", relation = TreeBuilder.SELF)
            )
        )
        assertEquals("t3", ws.activeTreeId)
        ws = TreeBuilder.stepActive(ws, 1)
        assertEquals("t1", ws.activeTreeId)
        ws = TreeBuilder.stepActive(ws, -1)
        assertEquals("t3", ws.activeTreeId)
        ws = ok(TreeBuilder.renameTree(ws, "t3", "Chess club"))
        assertEquals("Chess club", ws.tree("t3")!!.name)
        ws = ok(TreeBuilder.deleteTree(ws, "t3"))
        assertEquals("t1", ws.activeTreeId)
        assertEquals(2, ws.trees.size)
    }

    @Test
    fun sameContactReusableAsIndependentNodes() {
        var ws = workspaceWithTree()
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD,
            node("a", key = "sam", name = "Sam", relation = "friend")))
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD,
            node("b", key = "sam", name = "Sam", relation = "colleague")))
        ws = ok(add(ws, "a", TreeBuilder.Slot.RIGHT,
            node("c", key = "sam", name = "Sam", relation = "partner")))
        assertEquals(4, ws.activeTree!!.nodes.size)
        ws = ok(TreeBuilder.removeNode(ws, "t1", "a"))
        // a's whole branch (incl. side node c) goes; b, the other Sam, stays.
        assertEquals(setOf("root", "b"), ws.activeTree!!.nodes.keys)
    }

    @Test
    fun unlimitedChildrenAndDepth() {
        var ws = workspaceWithTree()
        for (i in 1..30) {
            ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD, node("c$i")))
        }
        var anchor = "root"
        for (i in 1..60) {
            ws = ok(add(ws, anchor, TreeBuilder.Slot.CHILD,
                node("d$i", relation = "member")))
            anchor = "d$i"
        }
        assertEquals(91, ws.activeTree!!.nodes.size)
        assertEquals(91, TreeBuilder.visibleIds(ws.activeTree!!).size)
        assertEquals(91, TreeBuilder.layout(ws.activeTree!!).size)
    }

    @Test
    fun nonRepeatableFatherEnforcedAcrossSlotsAndEdit() {
        var ws = workspaceWithTree()
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD,
            node("dad", relation = "father")))
        // Second Father as child: refused.
        assertEquals(
            TreeBuilder.Problem.NON_REPEATABLE,
            failed(add(ws, "root", TreeBuilder.Slot.CHILD,
                node("dad2", relation = "father")))
        )
        // Second Father as a side node: still refused (slots share the rule).
        assertEquals(
            TreeBuilder.Problem.NON_REPEATABLE,
            failed(add(ws, "root", TreeBuilder.Slot.RIGHT,
                node("dad3", relation = "father")))
        )
        // Mother is a different once-only relation: allowed.
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD,
            node("mom", relation = "mother")))
        // Editing Mother into a second Father: refused.
        assertEquals(
            TreeBuilder.Problem.NON_REPEATABLE,
            failed(TreeBuilder.editRelation(ws, "t1", "mom", "father"))
        )
        // But Dad himself may have a Father (per node instance).
        ws = ok(add(ws, "dad", TreeBuilder.Slot.CHILD,
            node("grandpa", relation = "father")))
        // Repeatable relations stack freely.
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD,
            node("sis1", relation = "sister")))
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD,
            node("sis2", relation = "sister")))
    }

    @Test
    fun sideNodesMaxOneEachSideTypedAndNested() {
        var ws = workspaceWithTree()
        ws = ok(add(ws, "root", TreeBuilder.Slot.LEFT,
            node("wife", relation = "wife")))
        ws = ok(add(ws, "root", TreeBuilder.Slot.RIGHT,
            node("partner", relation = "partner")))
        assertEquals(
            TreeBuilder.Problem.SIDE_OCCUPIED,
            failed(add(ws, "root", TreeBuilder.Slot.LEFT,
                node("x", relation = "friend")))
        )
        assertEquals(
            TreeBuilder.Problem.SIDE_OCCUPIED,
            failed(add(ws, "root", TreeBuilder.Slot.RIGHT,
                node("y", relation = "friend")))
        )
        // Side nodes nest: children and their own side node.
        ws = ok(add(ws, "wife", TreeBuilder.Slot.CHILD,
            node("kid", relation = "son")))
        ws = ok(add(ws, "wife", TreeBuilder.Slot.LEFT,
            node("inlaw", relation = "mother")))
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD,
            node("child1", relation = "daughter")))
        val layout = TreeBuilder.layout(ws.activeTree!!)
        assertTrue(layout.getValue("wife").x < layout.getValue("root").x)
        assertTrue(layout.getValue("partner").x > layout.getValue("root").x)
        assertEquals(
            layout.getValue("root").y, layout.getValue("wife").y, 0.01f
        )
        assertTrue(layout.getValue("kid").y > layout.getValue("wife").y)
        assertTrue(layout.getValue("inlaw").x < layout.getValue("wife").x)
        // No two visible nodes overlap (centres at least a node apart
        // when on the same row).
        val points = layout.entries.toList()
        for (i in points.indices) for (j in i + 1 until points.size) {
            val a = points[i].value
            val b = points[j].value
            if (kotlin.math.abs(a.y - b.y) < 1f) {
                assertTrue(
                    "${points[i].key} overlaps ${points[j].key}",
                    kotlin.math.abs(a.x - b.x) >= 150f
                )
            }
        }
    }

    @Test
    fun collapseSearchReorderUndoRedo() {
        var ws = workspaceWithTree()
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD,
            node("a", name = "Alpha", relation = "friend")))
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD,
            node("b", name = "Beta", relation = "friend")))
        ws = ok(add(ws, "a", TreeBuilder.Slot.CHILD,
            node("a1", name = "Alpine", relation = "member")))

        val history = TreeBuilder.History(present = ws)
        val collapsed = ok(TreeBuilder.setCollapsed(ws, "t1", "a", true))
        assertEquals(
            setOf("root", "a", "b"),
            TreeBuilder.visibleIds(collapsed.activeTree!!)
        )
        // Search finds the hidden node; expanding ancestors reveals it.
        val hits = TreeBuilder.search(collapsed.activeTree!!, "alpine") { it }
        assertEquals(listOf("a1"), hits.map { it.id })
        val revealed = TreeBuilder.expandAncestors(collapsed, "t1", "a1")
        assertTrue("a1" in TreeBuilder.visibleIds(revealed.activeTree!!))

        // Reorder branches among siblings.
        val moved = ok(TreeBuilder.moveBranch(ws, "t1", "b", -1))
        assertEquals(
            listOf("b", "a"), moved.activeTree!!.nodes.getValue("root").children
        )
        assertEquals(
            TreeBuilder.Problem.INVALID,
            failed(TreeBuilder.moveBranch(moved, "t1", "b", -1))
        )

        val pushed = history.push(collapsed)
        assertTrue(pushed.canUndo)
        assertEquals(ws, pushed.undo().present)
        assertEquals(collapsed, pushed.undo().redo().present)
        assertFalse(history.canUndo)
    }

    @Test
    fun relationshipManagerCustomFlagsAndDeleteRules() {
        var ws = workspaceWithTree()
        ws = ok(TreeBuilder.addRelationship(ws, "custom:mentor", "Mentor", false))
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD,
            node("m1", relation = "custom:mentor")))
        assertEquals(
            TreeBuilder.Problem.NON_REPEATABLE,
            failed(add(ws, "root", TreeBuilder.Slot.CHILD,
                node("m2", relation = "custom:mentor")))
        )
        // Used custom relation: deletion blocked with the usage count.
        val blocked = TreeBuilder.deleteRelationship(ws, "custom:mentor")
        assertEquals(TreeBuilder.Problem.RELATION_IN_USE, failed(blocked))
        assertEquals(
            "1", (blocked as TreeBuilder.Result.Failed).detail
        )
        // Built-ins cannot be deleted.
        assertEquals(
            TreeBuilder.Problem.BUILTIN,
            failed(TreeBuilder.deleteRelationship(ws, "father"))
        )
        // Making a duplicated repeatable relation once-only is refused.
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD,
            node("f1", relation = "friend")))
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD,
            node("f2", relation = "friend")))
        assertEquals(
            TreeBuilder.Problem.NON_REPEATABLE,
            failed(TreeBuilder.updateRelationship(ws, "friend", null, false))
        )
        // Unused custom relation deletes cleanly.
        ws = ok(TreeBuilder.addRelationship(ws, "custom:temp", "Temp", true))
        ws = ok(TreeBuilder.deleteRelationship(ws, "custom:temp"))
        assertEquals(null, ws.relation("custom:temp"))
        // Relaxing Father to repeatable lifts the enforcement.
        ws = ok(TreeBuilder.updateRelationship(ws, "father", null, true))
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD,
            node("dad1", relation = "father")))
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD,
            node("dad2", relation = "father")))
    }

    @Test
    fun migrationPreservesLegacyFamilyTree() {
        fun member(key: String, name: String) =
            FamilyTree.Member(key, name, "0100$key")
        var state = FamilyTree.setRoot(FamilyTree.State(), member("me", "Me"))
        fun rel(anchor: String, m: FamilyTree.Member, kind: String) {
            state = (FamilyTree.addRelative(state, anchor, m, kind)
                as FamilyTree.Result.Ok).state
        }
        rel("me", member("dad", "Dad"), FamilyTree.FATHER)
        rel("me", member("mom", "Mom"), FamilyTree.MOTHER)
        rel("me", member("sis", "Sis"), FamilyTree.SISTER)
        rel("dad", member("grandpa", "Grandpa"), FamilyTree.FATHER)
        // Disconnected pair.
        state = state.copy(
            members = state.members + ("x" to member("x", "X")) +
                ("y" to member("y", "Y")),
            edges = state.edges +
                FamilyTree.Edge("x", "y", FamilyTree.BROTHER) +
                FamilyTree.Edge("y", "x", FamilyTree.SIBLING)
        )
        val ws = TreeBuilder.migrateFamilyTree(state, "t1", "Family Tree")
        val tree = ws.activeTree!!
        assertEquals(7, tree.nodes.size)
        assertEquals("legacy:me", tree.rootId)
        assertEquals(
            TreeBuilder.SELF, tree.nodes.getValue("legacy:me").relationId
        )
        assertEquals(
            "father", tree.nodes.getValue("legacy:dad").relationId
        )
        assertEquals(
            "mother", tree.nodes.getValue("legacy:mom").relationId
        )
        // Grandpa hangs from Dad as his Father; nobody is lost.
        assertEquals(
            "legacy:dad",
            TreeBuilder.parentOf(tree, "legacy:grandpa")!!.first
        )
        assertTrue(tree.nodes.values.any { it.contactKey == "x" })
        assertTrue(tree.nodes.values.any { it.contactKey == "y" })
        assertEquals(7, TreeBuilder.visibleIds(tree).size)
    }

    @Test
    fun sanitizeBreaksCyclesAndDuplicateClaims() {
        val tree = TreeBuilder.Tree(
            id = "t1", name = "T", rootId = "root",
            nodes = mapOf(
                "root" to node("root", relation = TreeBuilder.SELF)
                    .copy(children = listOf("a", "a", "ghost")),
                "a" to node("a").copy(
                    children = listOf("root"), leftId = "a"
                )
            )
        )
        val clean = TreeBuilder.sanitize(tree)
        assertEquals(listOf("a"), clean.nodes.getValue("root").children)
        assertEquals(emptyList<String>(), clean.nodes.getValue("a").children)
        assertEquals(null, clean.nodes.getValue("a").leftId)
    }

    @Test
    fun storeCodecAndMergeRoundTrip() {
        var ws = workspaceWithTree()
        ws = ok(TreeBuilder.addRelationship(ws, "custom:mentor", "Mentor", false))
        ws = ok(add(ws, "root", TreeBuilder.Slot.LEFT,
            node("wife", relation = "wife").copy(collapsed = true)))
        ws = ok(add(ws, "root", TreeBuilder.Slot.CHILD,
            node("m1", relation = "custom:mentor")))
        val decoded = TreeStore.decode(TreeStore.encode(ws))
        assertEquals(TreeBuilder.ensureDefaults(ws), decoded)

        // Restore merge: same-id tree replaced, local extra tree kept.
        var local = ok(
            TreeBuilder.createTree(
                ws, "local", "Local only",
                node("me2", relation = TreeBuilder.SELF)
            )
        )
        local = TreeBuilder.setActive(local, "local")
        val merged = TreeBuilder.merge(local, decoded)
        assertEquals(setOf("t1", "local"), merged.trees.map { it.id }.toSet())
        assertEquals("t1", merged.activeTreeId)
    }
}
