package com.lephono.bisto

import com.lephono.bisto.core.Settings
import com.lephono.bisto.core.TreeBuilder
import com.lephono.bisto.core.SimIdentity
import com.lephono.bisto.data.Backup
import com.lephono.bisto.data.ContactTags
import com.lephono.bisto.data.Mark
import com.lephono.bisto.data.NotesStore
import com.lephono.bisto.data.TimedNote
import com.lephono.bisto.core.ActivityLog
import com.lephono.bisto.core.FamilyTree
import com.lephono.bisto.core.UssdHistoryEntry
import com.lephono.bisto.data.CallScreenPrefs
import com.lephono.bisto.data.ContactMeta
import com.lephono.bisto.data.RecentActivityLog
import com.lephono.bisto.data.SavedThemes
import com.lephono.bisto.platform.ScreeningAction
import com.lephono.bisto.platform.ScreeningConfig
import com.lephono.bisto.platform.ScreeningLogEntry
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
        assertTrue(text.contains("\"version\": 6"))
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

    @Test
    fun appDataRoundTripV6() {
        val appData = Backup.BackupAppData(
            savedThemes = listOf(
                SavedThemes.SavedTheme(
                    id = "th1", name = "Night", createdAt = 1L,
                    updatedAt = 2L, theme = Settings.THEME_AMOLED,
                    accent = 3, fontScale = 1.1f, fontStyle = "default"
                )
            ),
            screening = ScreeningConfig(
                enabled = true,
                privateAction = ScreeningAction.SILENCE,
                spamPrefixes = setOf("+1900", "0900"),
                internationalAction = ScreeningAction.REJECT,
                homeCountryCode = "+20",
                repeatAllowMinutes = 30
            ),
            screeningLog = listOf(
                ScreeningLogEntry(
                    1000L, "+1900555", "+1900555",
                    ScreeningAction.SILENCE, "spam-prefix"
                )
            ),
            callScreen = CallScreenPrefs.Config(
                dim = 0.6f, blurRadiusDp = 12f,
                endStyle = CallScreenPrefs.EndButtonStyle.PILL,
                endColorHex = "#123456", endSizeDp = 88,
                endShowLabel = true,
                endIcon = CallScreenPrefs.EndButtonIcon.X,
                showRecord = false
            ),
            hiddenGroups = setOf("sys:7", "my:3"),
            contactMeta = mapOf(
                "lookup-a" to ContactMeta.Meta(
                    hidden = true,
                    customFields = listOf(
                        ContactMeta.CustomField("Blood", "O+")
                    ),
                    relations = listOf(
                        ContactMeta.Relation(
                            "lookup-b", "B", "family", "sister"
                        )
                    ),
                    reminders = listOf(
                        ContactMeta.Reminder(
                            9L, "Call", 5000L,
                            ContactMeta.Reminder.KIND_CUSTOM, ""
                        )
                    ),
                    ringtoneTitle = "Bell",
                    contactName = "A",
                    localBirthday = "1990-01-02"
                )
            ),
            contactsSortMode = ContactMeta.SORT_FREQUENCY,
            activityLog = listOf(
                ActivityLog.Entry(
                    id = "a1", timeMillis = 3000L, kind = ActivityLog.NOTE,
                    title = "Note", route = ActivityLog.ROUTE_NOTE,
                    arg = "n1"
                )
            ),
            ussdHistory = listOf(
                UssdHistoryEntry("*011#", 3, "SIM 1", 4000L, "ok")
            ),
            callReminders = listOf(
                RecentActivityLog.ReminderEntry(
                    number = "0100", title = "Call back",
                    triggerAt = 9000L, createdAt = 8000L, id = 77L,
                    requestCode = 123, body = "body"
                )
            ),
            legacyFamilyTree = FamilyTree.State(
                members = mapOf(
                    "me" to FamilyTree.Member("me", "Me", "0100"),
                    "dad" to FamilyTree.Member("dad", "Dad", "0101")
                ),
                edges = listOf(
                    FamilyTree.Edge("me", "dad", "father"),
                    FamilyTree.Edge("dad", "me", "son")
                ),
                rootKey = "me"
            ),
            hiddenPhotoKeys = setOf("lookup-z"),
            extraPrefs = Backup.BackupExtraPrefs(
                incomingStyle = "TOP",
                notificationMode = "STANDARD",
                dialpadSimSubId = 3,
                scheduledBackupEnabled = true,
                scheduledBackupIntervalDays = 14,
                androidBubbles = false
            )
        )
        val settings = Settings(
            postCallBar = false, postCallDismissSec = 30,
            postCallSkipShort = false, postCallSkipBlocked = false,
            reconnectPrompt = false, reconnectCountdownSec = 45
        )
        val text = Backup.exportFull(
            settings = settings,
            styles = emptyMap(),
            groups = emptyList(),
            membership = emptyMap(),
            contacts = emptyList(),
            messages = emptyList(),
            blocklist = emptyList(),
            appData = appData
        )
        assertTrue(text.contains("\"version\": 6"))
        val restored = Backup.parse(text)
        assertEquals(6, restored.version)
        assertTrue(Backup.SECTION_APP_DATA in restored.sectionsPresent)
        assertEquals(appData, restored.appData)
        // Post-call/reconnect settings were dropped before v6.
        assertEquals(false, restored.settings?.postCallBar)
        assertEquals(30, restored.settings?.postCallDismissSec)
        assertEquals(false, restored.settings?.postCallSkipShort)
        assertEquals(false, restored.settings?.postCallSkipBlocked)
        assertEquals(false, restored.settings?.reconnectPrompt)
        assertEquals(45, restored.settings?.reconnectCountdownSec)
        // Selective restore can exclude the whole section.
        assertEquals(
            false,
            Backup.RestoreSelection(appData = false)
                .includes(Backup.SECTION_APP_DATA)
        )
    }

    @Test
    fun oldV5BackupParsesWithAppDataAbsent() {
        val v5 = """
            {"format":"lephono-backup","version":5,
             "sections":["settings","trees"],
             "settings":{},"styles":[],"groups":[]}
        """.trimIndent()
        val restored = Backup.parse(v5)
        assertEquals(5, restored.version)
        assertEquals(null, restored.appData)
        assertTrue(Backup.SECTION_APP_DATA !in restored.sectionsPresent)
        // Absent post-call fields keep their defaults, not garbage.
        assertEquals(true, restored.settings?.postCallBar)
        assertEquals(12, restored.settings?.postCallDismissSec)
    }

    @Test
    fun newerV7BackupRefused() {
        val v7 = """
            {"format":"lephono-backup","version":7,
             "sections":["settings"],"settings":{}}
        """.trimIndent()
        assertEquals(
            Backup.Inspection.TOO_NEW, Backup.inspect(v7)
        )
        assertTrue(Backup.parse(v7).isEmpty)
    }
}
