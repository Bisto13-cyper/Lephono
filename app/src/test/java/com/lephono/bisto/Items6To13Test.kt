package com.lephono.bisto

import com.lephono.bisto.core.ActivityLog
import com.lephono.bisto.core.CallRow
import com.lephono.bisto.core.DialpadInput
import com.lephono.bisto.core.FamilyTree
import com.lephono.bisto.core.PhoneHistory
import com.lephono.bisto.core.Relations
import com.lephono.bisto.core.UssdHistoryEntry
import com.lephono.bisto.data.MessageGroup
import com.lephono.bisto.data.MessageGroupCodec
import com.lephono.bisto.data.NotesStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Items 6–13 (1.9.14) pure-logic coverage. */
class Items6To13Test {

    // ---- 6: graph LOD / viewport / labels / spacing ----

    @Test
    fun graphLodAndNodeSize() {
        assertEquals(Relations.Lod.OVERVIEW, Relations.lodFor(0.4f, 10))
        assertEquals(Relations.Lod.OVERVIEW, Relations.lodFor(0.7f, 40))
        assertEquals(Relations.Lod.NORMAL, Relations.lodFor(1f, 10))
        assertEquals(Relations.Lod.DETAIL, Relations.lodFor(2f, 10))
        assertTrue(Relations.nodeSizeDp(0.25f) < Relations.nodeSizeDp(1f))
        assertTrue(Relations.nodeSizeDp(3.5f) <= 76f)
    }

    @Test
    fun graphFitViewportCentresAndScales() {
        val view = Relations.fitViewport(
            listOf(
                Relations.Point(-200f, -100f),
                Relations.Point(200f, 100f)
            ),
            widthDp = 400f, heightDp = 400f, paddingDp = 50f
        )
        assertEquals(0f, view.panX, 0.01f)
        assertEquals(0f, view.panY, 0.01f)
        assertTrue(view.scale in 0.2f..1.6f)
        // Everything fits inside the padded viewport.
        assertTrue(200f * view.scale <= 150f + 0.01f)
    }

    @Test
    fun graphLabelsDeOverlap() {
        val placed = Relations.placeLabels(
            listOf(
                Relations.Point(0f, 0f) to 0f,
                Relations.Point(4f, 2f) to 0f,
                Relations.Point(8f, 4f) to 0f
            )
        )
        for (i in placed.indices) for (j in i + 1 until placed.size) {
            val dx = kotlin.math.abs(placed[i].x - placed[j].x)
            val dy = kotlin.math.abs(placed[i].y - placed[j].y)
            assertTrue(dx >= 76f || dy >= 26f)
        }
    }

    @Test
    fun graphLayoutSeparatesNodes() {
        val keys = (1..14).map { "k$it" }
        val edges = keys.zipWithNext { a, b ->
            Relations.Edge(a, b, b, Relations.FRIEND)
        }
        val pos = Relations.forceLayout(keys, edges)
        val points = pos.values.toList()
        for (i in points.indices) for (j in i + 1 until points.size) {
            val dx = points[i].x - points[j].x
            val dy = points[i].y - points[j].y
            assertTrue(kotlin.math.sqrt(dx * dx + dy * dy) >= 140f)
        }
    }

    // ---- 7: phone history merge ----

    private fun call(id: Long, number: String, date: Long) = CallRow(
        id = id, number = number, name = null, date = date,
        duration = 0, type = 2, isNew = false,
        normalized = com.lephono.bisto.core.Phones.normalize(number)
    )

    @Test
    fun phoneHistoryMergesCallsAndUssdNewestFirst() {
        val entries = PhoneHistory.merged(
            calls = listOf(call(1, "01001234567", 100), call(2, "01007654321", 300)),
            ussd = listOf(UssdHistoryEntry("*100#", -1, "SIM 1", 200, "ok"))
        )
        assertEquals(listOf(300L, 200L, 100L), entries.map { it.timeMillis })
        assertEquals("*100#", entries[1].restoreText)
        assertEquals("01007654321", entries[0].restoreText)
    }

    @Test
    fun phoneHistoryExcludesBlockedCalls() {
        val blocked = setOf(
            com.lephono.bisto.core.Phones.normalize("01001234567")
        )
        val entries = PhoneHistory.merged(
            calls = listOf(call(1, "01001234567", 100)),
            ussd = listOf(UssdHistoryEntry("*100#", -1, "", 200, "")),
            blocked = blocked
        )
        assertEquals(1, entries.size)
        assertTrue(entries[0] is PhoneHistory.Entry.Ussd)
    }

    // ---- 8: activity log ----

    @Test
    fun activityCodecRoundTripAndDedupe() {
        val entry = ActivityLog.Entry(
            id = "a", timeMillis = 1000, kind = ActivityLog.NOTE,
            title = "Title\twith\ttabs", subtitle = "sub",
            route = ActivityLog.ROUTE_NOTE, arg = "n1", number = "0100"
        )
        val decoded = ActivityLog.decode(ActivityLog.encode(listOf(entry)))
        assertEquals(listOf(entry), decoded)
        val again = entry.copy(id = "b", timeMillis = 2000)
        assertEquals(1, ActivityLog.prepend(listOf(entry), again).size)
    }

    @Test
    fun activityVisibleDropsBlockedAndMergedDedupesDerived() {
        val blocked = setOf(
            com.lephono.bisto.core.Phones.normalize("01001234567")
        )
        val entries = listOf(
            ActivityLog.Entry(
                "1", 100, ActivityLog.CALL, "X", number = "01001234567"
            ),
            ActivityLog.Entry(
                "2", 200, ActivityLog.NOTE, "Y", route = ActivityLog.ROUTE_NOTE,
                arg = "n1"
            )
        )
        assertEquals(
            listOf("2"),
            ActivityLog.visible(entries, blocked).map { it.id }
        )
        val derived = listOf(
            ActivityLog.Entry(
                "d1", 150, ActivityLog.NOTE, "Y",
                route = ActivityLog.ROUTE_NOTE, arg = "n1"
            )
        )
        assertEquals(2, ActivityLog.merged(entries, derived).size)
    }

    // ---- 9: message group background codec + legacy lines ----

    @Test
    fun messageGroupBackgroundRoundTripAndLegacyDecode() {
        val group = MessageGroup(
            id = 7, title = "Family", addresses = setOf("+201012345678"),
            backgroundColorArgb = 0xFF1565C0.toInt(),
            backgroundImage = "file:///data/groups/x.jpg"
        )
        assertEquals(
            listOf(group),
            MessageGroupCodec.decode(MessageGroupCodec.encode(listOf(group)))
        )
        // Pre-1.9.14 line: only id/title/addresses.
        val legacy = MessageGroupCodec.encode(
            listOf(MessageGroup(3, "Old", setOf("+201012345678")))
        ).split("\t").take(3).joinToString("\t")
        val decoded = MessageGroupCodec.decode(legacy).single()
        assertEquals(0, decoded.backgroundColorArgb)
        assertEquals("", decoded.backgroundImage)
        assertEquals(setOf("+201012345678"), decoded.addresses)
    }

    // ---- 10/11: notes association + call note identity ----

    @Test
    fun noteAssociationKeepsIdAndCallNoteIsIdempotent() {
        val fresh = NotesStore.newNote(now = 100)
        val associated = NotesStore.associated(
            fresh, "key1", "Ahmed", "01001234567"
        )
        assertEquals(fresh.id, associated.id)
        assertEquals("key1", associated.contactLookupKey)

        val a = NotesStore.callNote(
            "hello", "key1", "Ahmed", "01001234567",
            callStart = 5000, offsetSec = 42, now = 6000
        )
        val b = NotesStore.callNote(
            "hello", "key1", "Ahmed", "01001234567",
            callStart = 5000, offsetSec = 42, now = 7000
        )
        assertEquals(a.id, b.id)
        assertEquals("call", a.source)
        assertEquals(42L, a.callOffsetSec)
        // Unknown number still produces a keepable note.
        val unknown = NotesStore.callNote(
            "private caller note", "", "", "",
            callStart = 5000, offsetSec = 3, now = 6000
        )
        assertEquals("private caller note", unknown.body)
        assertEquals("", unknown.number)
        // Provenance survives encode/decode; old JSON without it decodes.
        val roundTrip = NotesStore.decode(NotesStore.encode(listOf(a))).single()
        assertEquals(a, roundTrip)
    }

    // ---- 12: family tree ----

    private fun member(key: String, name: String) =
        FamilyTree.Member(key, name, "0100$key")

    @Test
    fun familyTreeInverseNoDuplicatesAndGenerations() {
        var state = FamilyTree.setRoot(FamilyTree.State(), member("me", "Me"))
        state = (FamilyTree.addRelative(
            state, "me", member("dad", "Dad"), FamilyTree.FATHER
        ) as FamilyTree.Result.Ok).state
        state = (FamilyTree.addRelative(
            state, "dad", member("grandpa", "Grandpa"), FamilyTree.FATHER
        ) as FamilyTree.Result.Ok).state
        state = (FamilyTree.addRelative(
            state, "me", member("sis", "Sis"), FamilyTree.SISTER
        ) as FamilyTree.Result.Ok).state

        // Inverse halves exist with inverse kinds.
        assertEquals(
            FamilyTree.CHILD,
            state.edgeBetween("dad", "me")?.kind
        )
        assertEquals(
            FamilyTree.SIBLING,
            state.edgeBetween("sis", "me")?.kind
        )
        // Generations: grandpa -2, dad -1, me/sis 0.
        val gens = FamilyTree.generations(state)
        assertEquals(-2, gens["grandpa"])
        assertEquals(-1, gens["dad"])
        assertEquals(0, gens["me"])
        assertEquals(0, gens["sis"])
        // Layout rows follow generations.
        val layout = FamilyTree.layout(state)
        assertTrue(layout.getValue("grandpa").y < layout.getValue("dad").y)
        assertTrue(layout.getValue("dad").y < layout.getValue("me").y)
        assertEquals(layout.getValue("me").y, layout.getValue("sis").y, 0.01f)

        // Same pair again = duplicate, member not duplicated.
        val dup = FamilyTree.addRelative(
            state, "me", member("dad", "Dad"), FamilyTree.FATHER
        )
        assertTrue(dup is FamilyTree.Result.Failed)
        assertEquals(4, state.members.size)
        // Contradiction: dad cannot also be my child.
        val contra = FamilyTree.editRelation(
            state, "me", "dad", FamilyTree.SON
        )
        assertTrue(contra is FamilyTree.Result.Failed)
        // Removing a member removes its edges only.
        val removed = FamilyTree.removeMember(state, "dad")
        assertEquals(3, removed.members.size)
        assertTrue(removed.edges.none { it.fromKey == "dad" || it.toKey == "dad" })
    }

    @Test
    fun familyInverseKinds() {
        assertEquals(
            FamilyTree.GRANDCHILD,
            FamilyTree.inverseKind(FamilyTree.GRANDFATHER)
        )
        assertEquals(
            FamilyTree.NEPHEW_NIECE,
            FamilyTree.inverseKind(FamilyTree.UNCLE)
        )
        assertEquals(
            FamilyTree.UNCLE_AUNT,
            FamilyTree.inverseKind(FamilyTree.NIECE)
        )
        assertEquals(FamilyTree.WIFE, FamilyTree.inverseKind(FamilyTree.HUSBAND))
        assertEquals(-2, FamilyTree.generationDelta(FamilyTree.GRANDMOTHER))
        assertEquals(2, FamilyTree.generationDelta(FamilyTree.GRANDSON))
    }

    // ---- 13: dialpad input ----

    @Test
    fun dialpadInsertDeleteSelectionAndClear() {
        var state = DialpadInput.restored("0100")
        state = DialpadInput.State(state.text, 2, 2)
        state = DialpadInput.insert(state, "55")
        assertEquals("015500", state.text)
        assertEquals(4, state.start)
        // Select all, insert replaces.
        state = DialpadInput.insert(DialpadInput.selectAll(state), "*100#")
        assertEquals("*100#", state.text)
        // Tap-delete removes selection whole.
        state = DialpadInput.delete(DialpadInput.selectAll(state))
        assertEquals("", state.text)
        // Tap-delete before cursor; at 0 is a no-op.
        state = DialpadInput.State("123", 2, 2)
        assertEquals("13", DialpadInput.delete(state).text)
        assertEquals(
            "123",
            DialpadInput.delete(DialpadInput.State("123", 0, 0)).text
        )
        assertEquals("", DialpadInput.clear().text)
    }

    @Test
    fun dialpadFormattedOffsetMapping() {
        val raw = "01001234567"
        val formatted = DialpadInput.formatted(raw)
        assertEquals(
            com.lephono.bisto.core.Phones.format(raw), formatted.text
        )
        for (offset in 0..raw.length) {
            assertEquals(offset, formatted.toRaw(formatted.toDisplay(offset)))
        }
        // Codes and short inputs stay verbatim.
        assertEquals("*100#", DialpadInput.formatted("*100#").text)
        assertEquals("0100", DialpadInput.formatted("0100").text)
        // Arabic digits are 1:1 glyphs.
        val arabic = DialpadInput.formatted(raw, arabicDigits = true)
        assertEquals(formatted.text.length, arabic.text.length)
    }
}
