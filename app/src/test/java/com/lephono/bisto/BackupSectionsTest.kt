package com.lephono.bisto

import com.lephono.bisto.core.ActivityLog
import com.lephono.bisto.core.ContactStyle
import com.lephono.bisto.core.FamilyTree
import com.lephono.bisto.core.Group
import com.lephono.bisto.core.Relations
import com.lephono.bisto.core.Settings
import com.lephono.bisto.core.SimIdentity
import com.lephono.bisto.core.TreeBuilder
import com.lephono.bisto.core.UssdHistoryEntry
import com.lephono.bisto.data.Backup
import com.lephono.bisto.data.CallScreenPrefs
import com.lephono.bisto.data.ContactMeta
import com.lephono.bisto.data.ContactTags
import com.lephono.bisto.data.ConversationMeta
import com.lephono.bisto.data.Mark
import com.lephono.bisto.data.MessageGroup
import com.lephono.bisto.data.NotesStore
import com.lephono.bisto.data.RecentActivityLog
import com.lephono.bisto.data.SavedThemes
import com.lephono.bisto.data.TimedNote
import com.lephono.bisto.platform.ScreeningAction
import com.lephono.bisto.platform.ScreeningConfig
import com.lephono.bisto.platform.ScreeningLogEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Item 6: App backup by section (Graph / Tree / Contacts / Themes /
 * Messages / Notes / App settings / Recents). Each section file
 * round-trips its own slice and carries none of the others; an old
 * full backup slices the same way, and merging all eight slices
 * reconstructs the full backup's data.
 */
class BackupSectionsTest {

    private val settings = Settings(
        theme = Settings.THEME_CUSTOM, accent = Settings.ACCENT_CUSTOM,
        customAccent = 0xFF123456.toInt(),
        language = Settings.LANG_DE, density = "compact",
        speedDial = mapOf("2" to "0100"),
        tabThemes = mapOf("contacts" to Settings.THEME_AMOLED),
        customThemeBackground = 0xFF101010.toInt(),
        fontScale = 1.15f, fontStyle = Settings.FONT_SERIF,
        iconStyle = Settings.ICON_OUTLINE,
        postCallDismissSec = 30
    )

    private val appData = Backup.BackupAppData(
        savedThemes = listOf(
            SavedThemes.SavedTheme(
                id = "th1", name = "Night", createdAt = 1L, updatedAt = 2L,
                theme = Settings.THEME_AMOLED, accent = 3,
                fontStyle = "default"
            )
        ),
        screening = ScreeningConfig(
            enabled = true, privateAction = ScreeningAction.SILENCE,
            spamPrefixes = setOf("0900"), homeCountryCode = "+20"
        ),
        screeningLog = listOf(
            ScreeningLogEntry(
                1000L, "0900555", "0900555",
                ScreeningAction.SILENCE, "spam-prefix"
            )
        ),
        callScreen = CallScreenPrefs.Config(dim = 0.6f, endSizeDp = 88),
        hiddenGroups = setOf("my:3"),
        contactMeta = mapOf(
            "lookup-a" to ContactMeta.Meta(
                hidden = true,
                customFields = listOf(ContactMeta.CustomField("Blood", "O+")),
                relations = listOf(
                    ContactMeta.Relation(
                        lookupKey = "lookup-b", nameSnapshot = "B",
                        kind = ContactMeta.Relation.CUSTOM, label = "mentor",
                        mode = Relations.MODE_CUSTOM_RECIPROCAL,
                        inverseLabel = "student", pairId = "pair-1"
                    )
                ),
                reminders = listOf(
                    ContactMeta.Reminder(
                        9L, "Call", 5000L,
                        ContactMeta.Reminder.KIND_CUSTOM, ""
                    )
                ),
                contactName = "A", localBirthday = "1990-01-02"
            )
        ),
        contactsSortMode = ContactMeta.SORT_FREQUENCY,
        activityLog = listOf(
            ActivityLog.Entry(
                id = "a1", timeMillis = 3000L, kind = ActivityLog.NOTE,
                title = "Note", route = ActivityLog.ROUTE_NOTE, arg = "n1"
            )
        ),
        ussdHistory = listOf(UssdHistoryEntry("*011#", 3, "SIM 1", 4000L, "ok")),
        callReminders = listOf(
            RecentActivityLog.ReminderEntry(
                number = "0100", title = "Call back", triggerAt = 9000L,
                createdAt = 8000L, id = 77L, requestCode = 123, body = "b"
            )
        ),
        legacyFamilyTree = FamilyTree.State(
            members = mapOf("me" to FamilyTree.Member("me", "Me", "0100")),
            edges = emptyList(), rootKey = "me"
        ),
        hiddenPhotoKeys = setOf("lookup-z"),
        extraPrefs = Backup.BackupExtraPrefs(
            incomingStyle = "TOP", notificationMode = "STANDARD",
            dialpadSimSubId = 3, scheduledBackupEnabled = true,
            scheduledBackupIntervalDays = 14, androidBubbles = false
        )
    )

    private val recents = listOf(
        Backup.BackupCall(
            number = "+20 100 123 4567", name = "A", date = 1111L,
            duration = 65L, type = 1, isNew = true,
            phoneAccountId = "acct-1", phoneAccountComponent = "comp"
        ),
        Backup.BackupCall(
            number = "0101", date = 2222L, duration = 0L, type = 3
        )
    )

    private val trees: TreeBuilder.Workspace = run {
        var ws = (TreeBuilder.createTree(
            TreeBuilder.Workspace(), "t1", "Family",
            TreeBuilder.Node("root", "me", "Me", "0100", TreeBuilder.SELF)
        ) as TreeBuilder.Result.Ok).workspace
        ws = (TreeBuilder.addRelationship(
            ws, "custom:mentor", "Mentor", true, maxCount = 3
        ) as TreeBuilder.Result.Ok).workspace
        ws
    }
    private val treeColors = TreeBuilder.TextColors(nameArgb = 0xFF112233L)

    private fun exportSection(kind: Backup.SectionKind): String =
        Backup.exportSection(
            kind = kind,
            settings = settings,
            styles = mapOf(
                "lookup-a" to ContactStyle("lookup-a", 7, 1, 3, "style-note")
            ),
            groups = listOf(Group(5L, "Crew", system = false, count = 1)),
            membership = mapOf(5L to setOf("lookup-a")),
            contacts = listOf(
                Backup.BackupContact(
                    "Alice", listOf("0100"), starred = true,
                    lookupKey = "lookup-a", emails = listOf("a@example.com")
                )
            ),
            messages = listOf(
                Backup.BackupMessage("0100", "msg-secret", 100L, 1, read = false)
            ),
            blocklist = setOf("0999"),
            tags = Backup.BackupTags(
                global = listOf(ContactTags.Tag("g1", "Family", 1, "general")),
                assignments = mapOf("lookup-a" to setOf("g1"))
            ),
            notes = Backup.BackupNotes(
                notes = listOf(
                    NotesStore.Note(
                        id = "n1", title = "T", body = "note-secret",
                        createdAt = 1L, updatedAt = 2L
                    )
                ),
                callNotes = mapOf(42L to "call note"),
                timedNotes = listOf(
                    TimedNote("t1", "0100", 1000L, 30L, 2000L, "timed", "SIM 1", 30L, 25L)
                ),
                marks = listOf(
                    Mark("m1", "0100", 1000L, 45L, 3000L, "mark", "/p.wav", 40L)
                )
            ),
            sims = Backup.BackupSims(
                identities = listOf(
                    SimIdentity(
                        key = "iccid:abc", subId = 3, iccidHash = "abc",
                        carrier = "Carrier", displayName = "Main",
                        manualNumber = "0100", isDefault = true
                    )
                ),
                contactLines = mapOf("lookup-a" to 3)
            ),
            messageMeta = Backup.BackupMessageMeta(
                starredKeys = setOf("0100|100"), mutedThreadIds = setOf(9L)
            ),
            conversationMeta = Backup.BackupConversationMeta(
                entries = mapOf(9L to ConversationMeta.Meta(pinned = true)),
                bubbleShape = "PILL"
            ),
            messageGroups = listOf(
                MessageGroup(1L, "Team", setOf("0100"), 0xFF0000FF.toInt())
            ),
            trees = trees,
            treeTextColors = treeColors,
            messageDrafts = mapOf("0100" to "draft-secret"),
            appData = appData,
            recents = recents
        )

    private fun section(kind: Backup.SectionKind): Backup.Restored =
        Backup.parse(exportSection(kind))

    @Test
    fun graphSectionRoundTripsRelationsOnly() {
        val text = exportSection(Backup.SectionKind.GRAPH)
        assertTrue(text.contains("section:graph"))
        assertFalse(text.contains("Blood"))
        assertFalse(text.contains("msg-secret"))
        assertFalse(text.contains("Alice"))
        val restored = Backup.parse(text)
        val relations = restored.appData?.contactMeta
            ?.get("lookup-a")?.relations.orEmpty()
        assertEquals(1, relations.size)
        assertEquals("mentor", relations[0].label)
        assertEquals("student", relations[0].inverseLabel)
        assertEquals(1, Backup.sectionCount(Backup.SectionKind.GRAPH, restored))
        assertTrue(restored.contacts.isEmpty())
        assertNull(restored.settings)
    }

    @Test
    fun treeSectionRoundTripsTreesColorsAndLegacy() {
        val restored = section(Backup.SectionKind.TREE)
        assertEquals(TreeBuilder.ensureDefaults(trees), restored.trees)
        assertEquals(treeColors, restored.treeTextColors)
        assertEquals(
            appData.legacyFamilyTree, restored.appData?.legacyFamilyTree
        )
        assertNull(restored.appData?.savedThemes)
        assertTrue(restored.contacts.isEmpty())
    }

    @Test
    fun contactsSectionRoundTripsWithoutRelationsOrSettings() {
        val text = exportSection(Backup.SectionKind.CONTACTS)
        assertFalse(text.contains("mentor"))
        assertFalse(text.contains("msg-secret"))
        val restored = Backup.parse(text)
        assertEquals(listOf("Alice"), restored.contacts.map { it.name })
        assertEquals(listOf("Crew"), restored.groups.map { it.first })
        assertEquals(setOf("lookup-a"), restored.groups[0].second.toSet())
        assertEquals("style-note", restored.styles.single().note)
        assertEquals(listOf("0999"), restored.blocklist)
        assertEquals(1, restored.tags.definitionCount)
        val meta = restored.appData?.contactMeta?.get("lookup-a")
        assertEquals("O+", meta?.customFields?.single()?.value)
        assertTrue(meta?.relations.orEmpty().isEmpty())
        assertEquals(setOf("my:3"), restored.appData?.hiddenGroups)
        assertEquals(setOf("lookup-z"), restored.appData?.hiddenPhotoKeys)
        assertNull(restored.settings)
        assertTrue(restored.messages.isEmpty())
    }

    @Test
    fun themesSectionRoundTripsThemeFieldsOnly() {
        val text = exportSection(Backup.SectionKind.THEMES)
        assertTrue(text.contains("\"themeSettings\""))
        assertFalse(text.contains("speedDial"))
        assertFalse(text.contains("\"language\""))
        val restored = Backup.parse(text)
        assertEquals(listOf("th1"), restored.appData?.savedThemes?.map { it.id })
        assertEquals(Settings.THEME_CUSTOM, restored.themeSettings?.theme)
        assertEquals(1.15f, restored.themeSettings?.fontScale)
        assertNull(restored.settings)
        // Merging onto current settings touches theme fields only.
        val current = Settings(language = Settings.LANG_AR, density = "cozy")
        val merged = Backup.withThemeFields(current, restored.themeSettings!!)
        assertEquals(Settings.THEME_CUSTOM, merged.theme)
        assertEquals(Settings.LANG_AR, merged.language)
        assertEquals("cozy", merged.density)
    }

    @Test
    fun messagesSectionRoundTripsMessagesMetaAndDrafts() {
        val text = exportSection(Backup.SectionKind.MESSAGES)
        assertFalse(text.contains("note-secret"))
        assertFalse(text.contains("Alice"))
        val restored = Backup.parse(text)
        assertEquals(listOf("msg-secret"), restored.messages.map { it.body })
        assertEquals(mapOf("0100" to "draft-secret"), restored.messageDrafts)
        assertEquals(setOf("0100|100"), restored.messageMeta.starredKeys)
        assertEquals("PILL", restored.conversationMeta.bubbleShape)
        assertEquals(listOf("Team"), restored.messageGroups.map { it.title })
        assertTrue(restored.notes.isEmpty)
    }

    @Test
    fun notesSectionRoundTripsAllNoteKinds() {
        val restored = section(Backup.SectionKind.NOTES)
        assertEquals(listOf("note-secret"), restored.notes.notes.map { it.body })
        assertEquals(mapOf(42L to "call note"), restored.notes.callNotes)
        assertEquals(1, restored.notes.timedNotes.size)
        assertEquals(1, restored.notes.marks.size)
        assertTrue(restored.messages.isEmpty())
        assertNull(restored.appData)
    }

    @Test
    fun appSettingsSectionExcludesThemeKeys() {
        val text = exportSection(Backup.SectionKind.APP_SETTINGS)
        assertFalse(text.contains("\"themeSettings\""))
        assertFalse(text.contains("\"tabThemes\""))
        assertFalse(text.contains("msg-secret"))
        val restored = Backup.parse(text)
        assertEquals(Settings.LANG_DE, restored.settings?.language)
        assertEquals(mapOf("2" to "0100"), restored.settings?.speedDial)
        assertEquals(30, restored.settings?.postCallDismissSec)
        assertEquals(1, restored.sims.identities.size)
        assertEquals(true, restored.appData?.screening?.enabled)
        assertEquals(88, restored.appData?.callScreen?.endSizeDp)
        assertEquals(appData.extraPrefs, restored.appData?.extraPrefs)
        assertNull(restored.appData?.savedThemes)
        assertNull(restored.appData?.activityLog)
        // Merging keeps the current theme, takes everything else.
        val current = Settings(theme = Settings.THEME_LIGHT)
        val merged = Backup.withNonThemeFields(current, restored.settings!!)
        assertEquals(Settings.THEME_LIGHT, merged.theme)
        assertEquals(Settings.LANG_DE, merged.language)
    }

    @Test
    fun recentsSectionRoundTripsCallHistoryAndLogs() {
        val text = exportSection(Backup.SectionKind.RECENTS)
        assertFalse(text.contains("msg-secret"))
        assertFalse(text.contains("Alice"))
        val restored = Backup.parse(text)
        assertEquals(recents, restored.recents)
        assertEquals(appData.activityLog, restored.appData?.activityLog)
        assertEquals(appData.ussdHistory, restored.appData?.ussdHistory)
        assertEquals(appData.callReminders, restored.appData?.callReminders)
        assertEquals(appData.screeningLog, restored.appData?.screeningLog)
        assertNull(restored.appData?.screening)
        assertEquals(
            recents.size + 4,
            Backup.sectionCount(Backup.SectionKind.RECENTS, restored)
        )
        // Duplicate identity ignores number formatting.
        assertEquals(
            Backup.BackupCall("+201001234567", date = 1111L, duration = 65L, type = 1)
                .dedupeKey,
            recents[0].dedupeKey
        )
    }

    @Test
    fun everySectionFileIsImportableAndScoped() {
        for (kind in Backup.SectionKind.entries) {
            val text = exportSection(kind)
            assertEquals(kind.id, Backup.Inspection.OK, Backup.inspect(text))
            assertTrue(text.contains(kind.marker))
            val restored = Backup.parse(text)
            assertTrue(kind.id, Backup.hasSectionData(kind, restored))
            // A section file holds no other section's data.
            for (other in Backup.SectionKind.entries) {
                if (other != kind) {
                    assertFalse(
                        "${kind.id} leaks ${other.id}",
                        Backup.hasSectionData(other, restored) &&
                            other != Backup.SectionKind.APP_SETTINGS &&
                            other != Backup.SectionKind.THEMES
                    )
                }
            }
        }
    }

    @Test
    fun oldFullBackupSlicesAndMergesBack() {
        // A pre-item-6 style full backup: no recents key, no markers,
        // theme fields inside settings.
        val full = Backup.parse(
            Backup.exportFull(
                settings = settings,
                styles = mapOf(
                    "lookup-a" to ContactStyle("lookup-a", 7, 1, 3, "style-note")
                ),
                groups = listOf(Group(5L, "Crew", system = false, count = 1)),
                membership = mapOf(5L to setOf("lookup-a")),
                contacts = listOf(Backup.BackupContact("Alice", listOf("0100"))),
                messages = listOf(Backup.BackupMessage("0100", "hi", 100L, 1)),
                blocklist = setOf("0999"),
                appData = appData,
                trees = trees,
                treeTextColors = treeColors
            )
        )
        assertTrue(full.recents.isEmpty())
        assertFalse(Backup.hasSectionData(Backup.SectionKind.RECENTS, full) &&
            full.recents.isNotEmpty())
        // Themes slice lifts theme fields out of the full settings.
        val themes = Backup.sliceForSection(Backup.SectionKind.THEMES, full)
        assertEquals(Settings.THEME_CUSTOM, themes.themeSettings?.theme)
        assertNull(themes.settings)
        // Graph + Contacts slices recombine contactMeta exactly.
        val merged = Backup.mergeSlices(
            Backup.SectionKind.entries.map { Backup.sliceForSection(it, full) }
        )
        assertEquals(appData, merged.appData)
        assertEquals(settings, merged.settings)
        assertEquals(Settings.THEME_CUSTOM, merged.themeSettings?.theme)
        assertEquals(listOf("Alice"), merged.contacts.map { it.name })
        assertEquals(TreeBuilder.ensureDefaults(trees), merged.trees)
    }

    @Test
    fun sectionSelectionsAreDisjointAndComplete() {
        val all = Backup.selectionForSections(Backup.SectionKind.entries)
        assertTrue(all.contacts && all.messages && all.settings &&
            all.blocklist && all.tags && all.notes && all.sims &&
            all.trees && all.appData && all.recents && all.themes &&
            all.stylesGroups)
        val graph = Backup.selectionForSection(Backup.SectionKind.GRAPH)
        assertTrue(graph.appData)
        assertFalse(graph.contacts || graph.settings || graph.themes ||
            graph.recents || graph.stylesGroups)
        val themes = Backup.selectionForSection(Backup.SectionKind.THEMES)
        assertTrue(themes.themes && themes.appData)
        assertFalse(themes.settings)
        val appSettings =
            Backup.selectionForSection(Backup.SectionKind.APP_SETTINGS)
        assertTrue(appSettings.settings && appSettings.sims)
        assertFalse(appSettings.themes || appSettings.stylesGroups)
    }
}
