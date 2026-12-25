package com.lephono.bisto

import com.lephono.bisto.core.Settings
import com.lephono.bisto.core.TreeBuilder
import com.lephono.bisto.core.SimIdentity
import com.lephono.bisto.data.Backup
import com.lephono.bisto.data.ContactTags
import com.lephono.bisto.data.Mark
import com.lephono.bisto.data.NotesStore
import com.lephono.bisto.data.TimedNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.9.13-debug: tags, notes and SIM identities survive
 * export -> (wipe) -> restore-parse, and old v2 backups still parse
 * with the new sections simply absent.
 */
class BackupRoundTripTest {

    private val tags = Backup.BackupTags(
        global = listOf(
            ContactTags.Tag("g1", "Family", 0xFF34A853.toInt(), "general"),
            ContactTags.Tag("g2", "Mobile", 0xFF5B8DEF.toInt(), "phone")
        ),
        locals = mapOf(
            "lookup-a" to listOf(
                ContactTags.Tag("local:x1", "VIP", 0xFFE91E63.toInt(), "general", local = true)
            )
        ),
        assignments = mapOf("lookup-a" to setOf("g1", "local:x1")),
        fieldTags = mapOf(
            "lookup-a" to listOf(ContactTags.FieldTag("g2", "phone", "01001234567"))
        )
    )

    private val notes = Backup.BackupNotes(
        notes = listOf(
            NotesStore.Note(
                id = "n1", title = "Title", body = "Body",
                createdAt = 100L, updatedAt = 200L, pinned = true,
                contactLookupKey = "lookup-a", contactName = "A", number = "0100"
            )
        ),
        callNotes = mapOf(42L to "call note"),
        timedNotes = listOf(
            TimedNote("t1", "0100", 1000L, 30L, 2000L, "timed", "SIM 1", 30L, 25L)
        ),
        marks = listOf(
            Mark("m1", "0100", 1000L, 45L, 3000L, "mark", "/path/rec.wav", 40L)
        )
    )

    private val sims = Backup.BackupSims(
        identities = listOf(
            SimIdentity(
                key = "iccid:abc", subId = 3, iccidHash = "abc",
                carrier = "Carrier", slotHistory = listOf(0, 1),
                displayName = "Main", manualNumber = "0100",
                description = "desc", badgeColor = 0xFF5B8DEF.toInt(),
                isDefault = true
            )
        ),
        contactLines = mapOf("lookup-a" to 3)
    )

    @Test
    fun tagsNotesSimsRoundTrip() {
        val text = Backup.exportFull(
            settings = Settings(),
            styles = emptyMap(),
            groups = emptyList(),
            membership = emptyMap(),
            contacts = emptyList(),
            messages = emptyList(),
            blocklist = emptyList(),
            tags = tags,
            notes = notes,
            sims = sims
        )
        val restored = Backup.parse(text)
        assertTrue(Backup.SECTION_TAGS in restored.sectionsPresent)
        assertTrue(Backup.SECTION_NOTES in restored.sectionsPresent)
        assertTrue(Backup.SECTION_SIMS in restored.sectionsPresent)
        assertEquals(tags.global, restored.tags.global)
        assertEquals(tags.locals, restored.tags.locals)
        assertEquals(tags.assignments, restored.tags.assignments)
        assertEquals(tags.fieldTags, restored.tags.fieldTags)
        assertEquals(notes.notes, restored.notes.notes)
        assertEquals(notes.callNotes, restored.notes.callNotes)
        assertEquals(notes.timedNotes, restored.notes.timedNotes)
        assertEquals(notes.marks, restored.notes.marks)
        assertEquals(sims.identities, restored.sims.identities)
        assertEquals(sims.contactLines, restored.sims.contactLines)
    }

    @Test
    fun oldV2BackupParsesWithNewSectionsAbsent() {
        val v2 = """
            {"format":"lephono-backup","version":2,
             "sections":["settings","blocklist"],
             "settings":{},"styles":[],"groups":[],"blocklist":["0100"]}
        """.trimIndent()
        val restored = Backup.parse(v2)
        assertEquals(listOf("0100"), restored.blocklist)
        assertTrue(restored.tags.isEmpty)
        assertTrue(restored.notes.isEmpty)
        assertTrue(restored.sims.isEmpty)
        assertTrue(Backup.SECTION_TAGS !in restored.sectionsPresent)
    }

    @Test
    fun treesAndMessageDraftsRoundTripV5() {
        var workspace = (TreeBuilder.createTree(
            TreeBuilder.Workspace(), "t1", "Family",
            TreeBuilder.Node("root", "me", "Me", "0100", TreeBuilder.SELF)
        ) as TreeBuilder.Result.Ok).workspace
        workspace = (TreeBuilder.addRelationship(
            workspace, "custom:mentor", "Mentor", false
        ) as TreeBuilder.Result.Ok).workspace
        workspace = (TreeBuilder.addNode(
            workspace, "t1", "root", TreeBuilder.Slot.LEFT,
            TreeBuilder.Node("wife", "wife-key", "Wife", "0101", "wife")
        ) as TreeBuilder.Result.Ok).workspace
        workspace = (TreeBuilder.addNode(
            workspace, "t1", "wife", TreeBuilder.Slot.CHILD,
            TreeBuilder.Node("kid", "kid-key", "Kid", "0102", "son")
        ) as TreeBuilder.Result.Ok).workspace
        workspace = (TreeBuilder.createTree(
            workspace, "t2", "Work",
            TreeBuilder.Node("me2", "me", "Me", "0100", TreeBuilder.SELF)
        ) as TreeBuilder.Result.Ok).workspace
        val drafts = mapOf("t:42" to "hello draft", "a:0100" to "second")

        val text = Backup.exportFull(
            settings = Settings(),
            styles = emptyMap(),
            groups = emptyList(),
            membership = emptyMap(),
            contacts = emptyList(),
            messages = emptyList(),
            blocklist = emptyList(),
            trees = workspace,
            messageDrafts = drafts
        )
        assertTrue(text.contains("\"version\": 5"))
        val restored = Backup.parse(text)
        assertTrue(Backup.SECTION_TREES in restored.sectionsPresent)
        assertTrue(Backup.SECTION_MESSAGES in restored.sectionsPresent)
        assertEquals(
            TreeBuilder.ensureDefaults(workspace), restored.trees
        )
        assertEquals(drafts, restored.messageDrafts)
    }

    @Test
    fun oldV4BackupParsesWithTreesAndDraftsAbsent() {
        val v4 = """
            {"format":"lephono-backup","version":4,
             "sections":["settings","messages"],
             "settings":{},"styles":[],"groups":[],"messages":[]}
        """.trimIndent()
        val restored = Backup.parse(v4)
        assertEquals(null, restored.trees)
        assertTrue(restored.messageDrafts.isEmpty())
        assertTrue(Backup.SECTION_TREES !in restored.sectionsPresent)
    }
}
