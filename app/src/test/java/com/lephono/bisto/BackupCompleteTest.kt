package com.lephono.bisto

import com.lephono.bisto.core.BackupCrypto
import com.lephono.bisto.core.BackupRotation
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.ContactCsv
import com.lephono.bisto.core.ContactProfile
import com.lephono.bisto.core.EmailRow
import com.lephono.bisto.core.Group
import com.lephono.bisto.core.PhoneRow
import com.lephono.bisto.core.Settings
import com.lephono.bisto.data.Backup
import com.lephono.bisto.data.BackupCompleteData
import com.lephono.bisto.data.BackupCompleteStore
import com.lephono.bisto.data.BackupFileEntry
import com.lephono.bisto.data.BackupRawDbRow
import com.lephono.bisto.data.BackupRawPref
import com.lephono.bisto.data.BackupSecretsData
import com.lephono.bisto.data.BackupSectionRegistry
import com.lephono.bisto.data.VCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * 1.9.28 items 5/37/38 (+4 codec side): complete backup payload,
 * password encryption, checksum verification, scheduled rotation,
 * and job/address in VCF/CSV. Android-side collect/apply (files,
 * prefs, Db) is exercised on device; everything pure round-trips here.
 */
class BackupCompleteTest {

    private val complete = BackupCompleteData(
        files = listOf(
            BackupFileEntry(
                path = "files/groups/pic.jpg", kindId = "contacts",
                sizeBytes = 3, sha256 = BackupCrypto.sha256Hex(
                    byteArrayOf(1, 2, 3)
                ),
                modifiedAt = 42L,
                base64 = Base64.getEncoder()
                    .encodeToString(byteArrayOf(1, 2, 3))
            ),
            BackupFileEntry(
                path = "files/recordings/call_1.wav", kindId = "recents",
                sizeBytes = 2, sha256 = BackupCrypto.sha256Hex(
                    byteArrayOf(4, 5)
                ),
                modifiedAt = 43L,
                base64 = Base64.getEncoder()
                    .encodeToString(byteArrayOf(4, 5))
            )
        ),
        rawPrefs = listOf(
            BackupRawPref(
                "lephono_future_store", "app-settings", "flag",
                "boolean", "true"
            ),
            BackupRawPref(
                "lephono_message_groups", "messages", "next_id",
                "long", "7"
            )
        ),
        rawDbRows = listOf(
            BackupRawDbRow(
                "future_table", "app-settings",
                mapOf(
                    "id" to ("long" to "1"),
                    "name" to ("string" to "x")
                )
            )
        ),
        providers = mapOf("future" to "{\"a\":1}"),
        providerKinds = mapOf("future" to "notes"),
        skipped = listOf("files/recordings/huge.wav (over the limit)")
    )

    private val secrets = BackupSecretsData(
        codes = listOf(
            BackupSecretsData.Code(
                label = "Bank", kind = 1, payload = "*123#",
                note = "n", created = 10L, lastUsed = 20L, uses = 3
            )
        ),
        pinSaltBase64 = "c2FsdA==",
        pinHashBase64 = "aGFzaA=="
    )

    private fun fullText(
        withSecrets: Boolean = false,
        withComplete: Boolean = true
    ): String = Backup.exportFull(
        settings = Settings(),
        styles = emptyMap(),
        groups = listOf(Group(1L, "Family", system = false, count = 1)),
        membership = mapOf(1L to setOf("lookup-a")),
        contacts = listOf(
            Backup.BackupContact(
                name = "Amina", numbers = listOf("01001234567"),
                starred = true, lookupKey = "lookup-a",
                emails = listOf("a@example.com"),
                jobTitle = "Engineer", company = "Acme",
                department = "Mobile", street = "12 Nile St",
                city = "Cairo", country = "Egypt", postalCode = "11511",
                mapLink = "https://maps.example/1", pinned = true,
                birthday = "1990-01-02", nickname = "Mina",
                note = "note", websites = listOf("https://example.com"),
                ringtoneUri = "content://ring/1",
                numberTypes = listOf(2), numberLabels = listOf("Work"),
                emailTypes = listOf(1), emailLabels = listOf(""),
                photoBase64 = "AQID"
            )
        ),
        messages = emptyList(),
        blocklist = emptyList(),
        complete = if (withComplete) complete else null,
        secretsEncryptedOrWarnedPlaintext =
            if (withSecrets) secrets else null,
        groupExtras = mapOf(
            "Family" to Backup.BackupGroupExtra(
                colour = 0xFF112233.toInt(),
                imageRelPath = "groups/pic.jpg"
            )
        )
    )

    // ---- Item 5: complete payload round-trip + slicing -----------------------

    @Test
    fun completeAndContactExtrasRoundTrip() {
        val restored = Backup.parse(fullText())
        assertEquals(complete, restored.complete)
        assertNull(restored.secrets)
        val contact = restored.contacts.single()
        assertEquals("Engineer", contact.jobTitle)
        assertEquals("Mobile", contact.department)
        assertEquals("12 Nile St", contact.street)
        assertEquals("Cairo", contact.city)
        assertEquals("1990-01-02", contact.birthday)
        assertEquals("Mina", contact.nickname)
        assertEquals(listOf("https://example.com"), contact.websites)
        assertEquals(listOf(2), contact.numberTypes)
        assertEquals("AQID", contact.photoBase64)
        assertEquals(
            Backup.BackupGroupExtra(0xFF112233.toInt(), "groups/pic.jpg"),
            restored.groupExtras["Family"]
        )
        assertTrue("complete" in restored.sectionsPresent)
    }

    @Test
    fun completeSlicesBySectionAndMergesBack() {
        val restored = Backup.parse(fullText(withSecrets = true))
        val contacts = Backup.sliceForSection(
            Backup.SectionKind.CONTACTS, restored
        )
        assertEquals(
            listOf("files/groups/pic.jpg"),
            contacts.complete?.files?.map { it.path }
        )
        assertNull("secrets never ride Contacts", contacts.secrets)
        val recents = Backup.sliceForSection(
            Backup.SectionKind.RECENTS, restored
        )
        assertEquals(
            listOf("files/recordings/call_1.wav"),
            recents.complete?.files?.map { it.path }
        )
        val appSettings = Backup.sliceForSection(
            Backup.SectionKind.APP_SETTINGS, restored
        )
        assertEquals(secrets, appSettings.secrets)
        assertEquals(
            setOf("lephono_future_store"),
            appSettings.complete?.rawPrefs?.map { it.file }?.toSet()
        )
        val merged = Backup.mergeSlices(
            Backup.SectionKind.entries.map {
                Backup.sliceForSection(it, restored)
            }
        )
        assertEquals(complete.files.toSet(), merged.complete?.files?.toSet())
        assertEquals(secrets, merged.secrets)
        assertEquals(restored.groupExtras, merged.groupExtras)
    }

    @Test
    fun registryDefaultsKeepFutureStoresBackedUp() {
        assertEquals(
            Backup.SectionKind.APP_SETTINGS,
            BackupSectionRegistry.kindForPrefsFile("lephono_brand_new")
        )
        assertEquals(
            Backup.SectionKind.APP_SETTINGS,
            BackupSectionRegistry.kindForFilePath("files/newdir/x.bin")
        )
        assertEquals(
            Backup.SectionKind.CONTACTS,
            BackupSectionRegistry.kindForFilePath("files/groups/x.jpg")
        )
        assertTrue(
            "lephono_app_lock" in BackupSectionRegistry.EXCLUDED_PREFS_FILES
        )
        assertTrue("codes" in BackupSectionRegistry.SECRET_DB_TABLES)
    }

    @Test
    fun secretsCodecRoundTrips() {
        val json = BackupCompleteStore.secretsToJson(secrets)
        assertEquals(secrets, BackupCompleteStore.secretsFromJson(json))
        val completeJson = BackupCompleteStore.completeToJson(complete)
        assertEquals(
            complete, BackupCompleteStore.completeFromJson(completeJson)
        )
    }

    // ---- Item 38: checksum + verification ------------------------------------

    @Test
    fun checksumVerifiesAndTamperingIsCaught() {
        val text = fullText()
        assertEquals(Backup.Checksum.OK, Backup.checksumState(text))
        val verification = Backup.verify(text)
        assertTrue(verification.ok)
        assertEquals(2, verification.fileCount)
        assertEquals(5L, verification.fileBytes)
        assertEquals(complete.skipped, verification.skipped)
        assertFalse(verification.hasSecrets)

        val tampered = text.replace("Amina", "Emina")
        assertEquals(Backup.Checksum.MISMATCH, Backup.checksumState(tampered))
        assertFalse(Backup.verify(tampered).ok)
    }

    @Test
    fun oldBackupWithoutChecksumOrCompleteStillRestores() {
        val old = """
            {"format":"lephono-backup","version":6,
             "sections":["settings","contacts"],
             "settings":{"theme":"dark"},
             "contacts":[{"name":"Old","numbers":["0100"]}]}
        """.trimIndent()
        assertEquals(Backup.Inspection.OK, Backup.inspect(old))
        assertEquals(Backup.Checksum.ABSENT, Backup.checksumState(old))
        val restored = Backup.parse(old)
        assertEquals("Old", restored.contacts.single().name)
        assertNull(restored.complete)
        assertNull(restored.secrets)
        assertTrue(Backup.verify(old).ok)
    }

    // ---- Item 37: encryption ---------------------------------------------------

    @Test
    fun encryptedBackupRoundTripsAndWrongPasswordFailsHonestly() {
        val plain = fullText(withSecrets = true)
        val encrypted = Backup.encryptBackup(plain, "correct horse".toCharArray())
        assertTrue(Backup.isEncrypted(encrypted))
        assertFalse(encrypted.contains("Bank"))
        assertFalse(encrypted.contains("*123#"))
        assertEquals(
            Backup.Inspection.NOT_A_BACKUP, Backup.inspect(encrypted)
        )

        val opened = Backup.parseEncrypted(
            encrypted, "correct horse".toCharArray()
        )
        assertTrue(opened is Backup.EncryptedOpen.Ok)
        val restored = (opened as Backup.EncryptedOpen.Ok).restored
        assertTrue(restored.fromEncrypted)
        assertEquals(secrets, restored.secrets)
        assertEquals(complete, restored.complete)

        assertEquals(
            Backup.EncryptedOpen.WrongPasswordOrCorrupt,
            Backup.parseEncrypted(encrypted, "wrong".toCharArray())
        )
        assertEquals(
            Backup.EncryptedOpen.NotEncryptedBackup,
            Backup.parseEncrypted(plain, "correct horse".toCharArray())
        )
        // Verification needs the password; without it, not ok.
        assertFalse(Backup.verify(encrypted).ok)
        val verified = Backup.verify(encrypted, "correct horse".toCharArray())
        assertTrue(verified.ok)
        assertTrue(verified.encrypted)
        assertTrue(verified.hasSecrets)
    }

    @Test
    fun cryptoRejectsTamperedCiphertext() {
        val encrypted = BackupCrypto.encrypt(
            "hello", "pw1234".toCharArray()
        )
        val lines = encrypted.lines().toMutableList()
        val bodyAt = lines.indexOfFirst { it.isBlank() } + 1
        val body = lines[bodyAt]
        lines[bodyAt] = (if (body[0] == 'A') 'B' else 'A') +
            body.substring(1)
        assertEquals(
            BackupCrypto.DecryptResult.WrongPasswordOrCorrupt,
            BackupCrypto.decrypt(
                lines.joinToString("\n"), "pw1234".toCharArray()
            )
        )
    }

    // ---- Item 38: rotation -----------------------------------------------------

    @Test
    fun rotationKeepsNewestNAndTouchesNothingElse() {
        val candidates = listOf(
            BackupRotation.Candidate("lephono-backup-20270101-100000.json", 100),
            BackupRotation.Candidate("lephono-backup-20270102-100000.json", 200),
            BackupRotation.Candidate("lephono-backup-20270103-100000.json", 300),
            BackupRotation.Candidate("lephono-backup-20270104-100000.json", 400),
            BackupRotation.Candidate("family-photo.jpg", 50),
            BackupRotation.Candidate("lephono-contacts-backup.json", 60)
        )
        assertEquals(
            listOf(
                "lephono-backup-20270102-100000.json",
                "lephono-backup-20270101-100000.json"
            ),
            BackupRotation.planDeletion(candidates, keep = 2)
        )
        assertTrue(BackupRotation.planDeletion(candidates, keep = 50).isEmpty())
        // keep is clamped to at least 1: never delete the last backup.
        assertEquals(
            3, BackupRotation.planDeletion(candidates, keep = 0).size
        )
    }

    // ---- Item 5: VCF / CSV job+address -----------------------------------------

    @Test
    fun vcardCarriesJobAndAddress() {
        val contact = Contact(
            id = 1L, lookupKey = "k", name = "Amina",
            numbers = listOf(PhoneRow("0100", "0100", 2, "")),
            starred = false, photoUri = null, groupIds = emptyList(),
            sortKey = "Amina", keys = listOf("k"),
            emails = listOf(EmailRow("a@example.com", 1, ""))
        )
        val text = VCard.build(
            contact, "1990-01-02", emptyList(), emptyList(), "",
            ContactProfile.JobInfo("Engineer", "Acme; Inc", "Mobile"),
            ContactProfile.AddressInfo(
                street = "12 Nile St", city = "Cairo",
                country = "Egypt", postalCode = "11511",
                mapLink = "https://maps.example/1"
            ),
            pinned = true
        )
        assertTrue(text.contains("TITLE:Engineer"))
        assertTrue(text.contains("ADR:;;12 Nile St;Cairo;;11511;Egypt"))
        val parsed = VCard.parse(text).single()
        assertEquals("Engineer", parsed.jobTitle)
        assertEquals("Acme; Inc", parsed.company)
        assertEquals("Mobile", parsed.department)
        assertEquals("12 Nile St", parsed.street)
        assertEquals("Cairo", parsed.city)
        assertEquals("Egypt", parsed.country)
        assertEquals("11511", parsed.postalCode)
        assertEquals("https://maps.example/1", parsed.mapLink)
        assertTrue(parsed.pinned)
    }

    @Test
    fun csvCarriesJobAndAddress() {
        val row = ContactCsv.Row(
            name = "Amina", phones = listOf("01001234567"),
            company = "Acme", jobTitle = "Engineer", department = "Mobile",
            street = "12 Nile St", city = "Cairo", country = "Egypt",
            postalCode = "11511", mapLink = "https://maps.example/1",
            pinned = true
        )
        val text = ContactCsv.build(
            listOf(row), ContactCsv.EXPORT_FIELDS.toSet()
        )
        val parsed = ContactCsv.parse(text).rows.single()
        assertEquals("Mobile", parsed.department)
        assertEquals("12 Nile St", parsed.street)
        assertEquals("Cairo", parsed.city)
        assertEquals("Egypt", parsed.country)
        assertEquals("11511", parsed.postalCode)
        assertEquals("https://maps.example/1", parsed.mapLink)
        assertTrue(parsed.pinned)
        // Google-style headers land in the structured parts too.
        val google = "Name,Phone 1 - Value,Organization Name," +
            "Organization Title,Organization Department," +
            "Address 1 - Street,Address 1 - City," +
            "Address 1 - Postal Code,Address 1 - Country\r\n" +
            "Amina,01001234567,Acme,Engineer,Mobile,12 Nile St," +
            "Cairo,11511,Egypt\r\n"
        val fromGoogle = ContactCsv.parse(google).rows.single()
        assertEquals("Mobile", fromGoogle.department)
        assertEquals("Cairo", fromGoogle.city)
        assertEquals("11511", fromGoogle.postalCode)
    }
}
