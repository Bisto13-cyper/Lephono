package com.lephono.bisto

import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.ContactListCore
import com.lephono.bisto.core.ContactProfile
import com.lephono.bisto.core.Settings
import com.lephono.bisto.data.Backup
import com.lephono.bisto.data.ContactMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.9.26 Batch 2 (items 1.3, 2.1, 4, 6): pure logic for Job/Address,
 * maps URI building/escaping, pin partitioning/dedupe, relationship
 * label selection, and the backup round-trip of the new fields.
 * (Drive removal itself is grep-verified; old backup files parsing is
 * covered by the legacy-file test below.)
 */
class Batch1926Batch2Test {

    // ---- 2.1 Job / Address model -------------------------------------

    @Test
    fun jobPartialAndDisplay() {
        assertTrue(ContactProfile.JobInfo().isEmpty)
        assertEquals(
            "Teacher",
            ContactProfile.JobInfo(title = " Teacher ").displayLine()
        )
        assertEquals(
            "Teacher \u00b7 School \u00b7 Science",
            ContactProfile.JobInfo("Teacher", "School", "Science")
                .displayLine()
        )
        assertEquals(
            "School \u00b7 Science",
            ContactProfile.JobInfo(company = "School", department = "Science")
                .displayLine()
        )
    }

    @Test
    fun addressPartialLegacyAndDisplay() {
        assertTrue(ContactProfile.AddressInfo().isEmpty)
        assertEquals(
            "Cairo",
            ContactProfile.AddressInfo(city = " Cairo ").displayText()
        )
        assertEquals(
            "12 Nile St, Cairo, 11511, Egypt",
            ContactProfile.AddressInfo(
                street = "12 Nile St", city = "Cairo", country = "Egypt",
                postalCode = "11511"
            ).displayText()
        )
        // Legacy formatted-only address still displays as-is.
        val legacy = ContactProfile.AddressInfo(formatted = "Old Street 5")
        assertFalse(legacy.isEmpty)
        assertEquals("Old Street 5", legacy.displayText())
        // A map link alone is not empty, but is not address text.
        val linkOnly = ContactProfile.AddressInfo(
            mapLink = "https://maps.example.com/x"
        )
        assertFalse(linkOnly.isEmpty)
        assertEquals("", linkOnly.displayText())
    }

    @Test
    fun jobAddressFieldRoundTrip() {
        val job = ContactProfile.JobInfo("Teacher", "School", "Science")
        assertEquals(
            job,
            ContactProfile.jobFromFields(ContactProfile.jobToFields(job))
        )
        val address = ContactProfile.AddressInfo(
            street = "12 Nile St", city = "Cairo", country = "Egypt",
            postalCode = "11511", mapLink = "https://maps.example.com/x"
        )
        assertEquals(
            address,
            ContactProfile.addressFromFields(
                ContactProfile.addressToFields(address)
            )
        )
        // Legacy formatted-only survives; structured makes it redundant.
        val legacy = ContactProfile.AddressInfo(formatted = "Old Street 5")
        assertEquals(
            legacy,
            ContactProfile.addressFromFields(
                ContactProfile.addressToFields(legacy)
            )
        )
        assertFalse(
            ContactProfile.addressToFields(address).containsKey("address")
        )
        assertTrue(ContactProfile.jobToFields(ContactProfile.JobInfo()).isEmpty())
        assertTrue(
            ContactProfile.addressToFields(ContactProfile.AddressInfo())
                .isEmpty()
        )
    }

    // ---- 2.1 maps URI -------------------------------------------------

    @Test
    fun geoUriEscapes() {
        assertEquals(
            "geo:0,0?q=12%20Nile%20St%2C%20Cairo",
            ContactProfile.geoUri(
                ContactProfile.AddressInfo(
                    street = "12 Nile St", city = "Cairo"
                )
            )
        )
        // Arabic + reserved characters are percent-encoded UTF-8.
        val uri = ContactProfile.geoUri(
            ContactProfile.AddressInfo(city = "القاهرة & الجيزة?")
        )!!
        assertTrue(uri.startsWith("geo:0,0?q="))
        assertFalse(uri.contains(" "))
        assertFalse(uri.contains("&"))
        assertFalse(uri.contains("?q=") && uri.count { it == '?' } > 1)
        assertNull(ContactProfile.geoUri(ContactProfile.AddressInfo()))
        assertNull(
            ContactProfile.geoUri(
                ContactProfile.AddressInfo(mapLink = "https://x.example")
            )
        )
    }

    @Test
    fun mapUriPrefersSafeLinkThenGeo() {
        val withLink = ContactProfile.AddressInfo(
            city = "Cairo", mapLink = "https://maps.example.com/pin"
        )
        assertEquals(
            "https://maps.example.com/pin", ContactProfile.mapUri(withLink)
        )
        assertEquals(
            "geo:1,2",
            ContactProfile.mapUri(
                ContactProfile.AddressInfo(mapLink = "geo:1,2")
            )
        )
        // Unsafe / malformed links are never handed to an intent.
        for (bad in listOf(
            "javascript:alert(1)", "file:///etc/passwd",
            "https://exa mple.com", "maps.example.com/no-scheme"
        )) {
            assertEquals(
                "geo:0,0?q=Cairo",
                ContactProfile.mapUri(
                    ContactProfile.AddressInfo(city = "Cairo", mapLink = bad)
                )
            )
        }
        assertNull(ContactProfile.mapUri(ContactProfile.AddressInfo()))
    }

    // ---- 6 pin partitioning ------------------------------------------

    private fun contact(id: Long, key: String, name: String) = Contact(
        id = id, lookupKey = key, name = name, numbers = emptyList(),
        starred = false, photoUri = null, groupIds = emptyList(),
        sortKey = name, keys = emptyList()
    )

    @Test
    fun pinPartitionDedupeAndOrder() {
        val a = contact(1, "a", "Alice")
        val b = contact(2, "b", "Bob")
        val c = contact(3, "c", "Carol")
        val (pinned, rest) = ContactListCore.partitionPinned(
            listOf(c, a, b, a), setOf("a", "c"), searching = false
        )
        // Sort order preserved inside sections; pinned not repeated
        // below; duplicate rows collapse to one.
        assertEquals(listOf(c, a), pinned)
        assertEquals(listOf(b), rest)
    }

    @Test
    fun pinSearchShowsOnceAndNoPinsNoSection() {
        val a = contact(1, "a", "Alice")
        val b = contact(2, "b", "Bob")
        val (pinned, rest) = ContactListCore.partitionPinned(
            listOf(a, b, a), setOf("a"), searching = true
        )
        assertTrue(pinned.isEmpty())
        assertEquals(listOf(a, b), rest)
        val (none, all) = ContactListCore.partitionPinned(
            listOf(a, b), emptySet(), searching = false
        )
        assertTrue(none.isEmpty())
        assertEquals(listOf(a, b), all)
    }

    @Test
    fun prunePinnedDropsDeleted() {
        assertEquals(
            setOf("a"),
            ContactListCore.prunePinned(setOf("a", "gone"), setOf("a", "b"))
        )
        assertTrue(
            ContactListCore.prunePinned(setOf("gone"), emptySet()).isEmpty()
        )
    }

    // ---- 4 relationship label selection ------------------------------

    @Test
    fun relationLabelSelection() {
        assertEquals(
            listOf("Wife", "Colleague"),
            ContactListCore.selectRelationLabels(
                listOf(" Wife ", "", "Wife", "Colleague")
            )
        )
        assertEquals(
            3,
            ContactListCore.selectRelationLabels(
                listOf("a", "b", "c", "d")
            ).size
        )
        assertTrue(ContactListCore.selectRelationLabels(emptyList()).isEmpty())
        assertTrue(
            ContactListCore.selectRelationLabels(listOf(" ", "")).isEmpty()
        )
    }

    // ---- 2.1/6 backup round-trip + 1.3 old files ---------------------

    private fun fullBackupText(): String = Backup.exportFull(
        settings = Settings(),
        styles = emptyMap(),
        groups = emptyList(),
        membership = emptyMap(),
        contacts = listOf(
            Backup.BackupContact(
                name = "Alice", numbers = listOf("0100"),
                lookupKey = "lookup-a",
                jobTitle = "Teacher", company = "School",
                department = "Science", street = "12 Nile St",
                city = "Cairo", country = "Egypt", postalCode = "11511",
                mapLink = "https://maps.example.com/x", pinned = true
            ),
            Backup.BackupContact(
                name = "Bob", numbers = listOf("0200"),
                lookupKey = "lookup-b", address = "Old Street 5"
            )
        ),
        messages = emptyList(),
        blocklist = emptyList(),
        appData = Backup.BackupAppData(
            contactMeta = mapOf(
                "lookup-a" to ContactMeta.Meta(
                    pinned = true,
                    mapLink = "https://maps.example.com/x",
                    contactName = "Alice"
                ),
                "lookup-pin-only" to ContactMeta.Meta(pinned = true)
            )
        )
    )

    @Test
    fun backupRoundTripsJobAddressPinMapLink() {
        val restored = Backup.parse(fullBackupText())
        val alice = restored.contacts.first { it.name == "Alice" }
        assertEquals("Teacher", alice.jobTitle)
        assertEquals("School", alice.company)
        assertEquals("Science", alice.department)
        assertEquals("12 Nile St", alice.street)
        assertEquals("Cairo", alice.city)
        assertEquals("Egypt", alice.country)
        assertEquals("11511", alice.postalCode)
        assertEquals("https://maps.example.com/x", alice.mapLink)
        assertTrue(alice.pinned)
        val bob = restored.contacts.first { it.name == "Bob" }
        assertEquals("Old Street 5", bob.address)
        assertFalse(bob.pinned)
        val meta = restored.appData!!.contactMeta!!["lookup-a"]!!
        assertTrue(meta.pinned)
        assertEquals("https://maps.example.com/x", meta.mapLink)
    }

    @Test
    fun contactsSectionCarriesPinOnlyMetaAndProfile() {
        val text = Backup.exportSection(
            kind = Backup.SectionKind.CONTACTS,
            settings = Settings(),
            styles = emptyMap(),
            groups = emptyList(),
            membership = emptyMap(),
            contacts = listOf(
                Backup.BackupContact(
                    name = "Alice", numbers = listOf("0100"),
                    lookupKey = "lookup-a", jobTitle = "Teacher",
                    city = "Cairo", pinned = true
                )
            ),
            messages = emptyList(),
            blocklist = emptyList(),
            appData = Backup.BackupAppData(
                contactMeta = mapOf(
                    "lookup-pin-only" to ContactMeta.Meta(pinned = true),
                    "lookup-link-only" to ContactMeta.Meta(
                        mapLink = "https://maps.example.com/y"
                    )
                )
            )
        )
        val restored = Backup.parse(text)
        val slice = Backup.sliceForSection(
            Backup.SectionKind.CONTACTS, restored
        )
        assertEquals("Teacher", slice.contacts.single().jobTitle)
        assertEquals("Cairo", slice.contacts.single().city)
        assertTrue(slice.contacts.single().pinned)
        val metas = slice.appData!!.contactMeta!!
        assertTrue(metas["lookup-pin-only"]!!.pinned)
        assertEquals(
            "https://maps.example.com/y", metas["lookup-link-only"]!!.mapLink
        )
        // Merging slices keeps pin/mapLink.
        val merged = Backup.mergeSlices(listOf(slice))
        assertTrue(
            merged.appData!!.contactMeta!!["lookup-pin-only"]!!.pinned
        )
    }

    @Test
    fun oldBackupWithoutNewKeysStillParses() {
        // Pre-2.1/6 file shape (as an old Drive-downloaded backup would
        // look): no job/address/pin keys anywhere.
        val old = """
            {"format":"lephono-backup","version":6,
             "sections":["contacts","appData"],
             "contacts":[{"name":"Alice","numbers":["0100"],
                          "starred":true,"lookupKey":"lookup-a"}],
             "appData":{"contactMeta":{"lookup-a":{"hidden":false,
                          "name":"Alice","fields":[],"relations":[],
                          "reminders":[],"ring":"","ringTitle":""}}}}
        """.trimIndent()
        val restored = Backup.parse(old)
        assertEquals(1, restored.contacts.size)
        assertEquals("", restored.contacts.single().jobTitle)
        assertFalse(restored.contacts.single().pinned)
        val meta = restored.appData!!.contactMeta!!["lookup-a"]!!
        assertFalse(meta.pinned)
        assertEquals("", meta.mapLink)
        assertEquals(Backup.Inspection.OK, Backup.inspect(old))
    }
}
