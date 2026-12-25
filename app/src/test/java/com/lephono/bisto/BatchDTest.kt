package com.lephono.bisto

import com.lephono.bisto.core.DriveBackupCore
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.SimBadges
import com.lephono.bisto.core.SimIdentitiesCodec
import com.lephono.bisto.core.SimIdentity
import com.lephono.bisto.core.SimManualNumber
import com.lephono.bisto.core.SimNetworkLabel
import com.lephono.bisto.core.SmartKind
import com.lephono.bisto.core.SmartTextRecognizer
import com.lephono.bisto.data.Backup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch D items 6/10/11/12: Drive backup decisions, SIM badge labels,
 * manual SIM number, and phone/USSD detection improvements.
 */
class BatchDTest {

    // ---- Item 6: Drive ------------------------------------------------------

    private val marker = mapOf(
        DriveBackupCore.PROP_MARKER_KEY to DriveBackupCore.PROP_MARKER_VALUE,
        DriveBackupCore.PROP_SHA256 to "abc"
    )

    @Test
    fun driveOnlyImportableBackupsAreListed() {
        assertTrue(
            DriveBackupCore.isImportable(
                "lephono-backup-20261224-2130.json", "application/json",
                1234, marker, trashed = false
            )
        )
        // Not ours, trashed, empty, wrong name, wrong type: never listed.
        assertFalse(
            DriveBackupCore.isImportable(
                "lephono-backup-20261224-2130.json", "application/json",
                1234, emptyMap(), trashed = false
            )
        )
        assertFalse(
            DriveBackupCore.isImportable(
                "lephono-backup-20261224-2130.json", "application/json",
                1234, marker, trashed = true
            )
        )
        assertFalse(
            DriveBackupCore.isImportable(
                "lephono-backup-20261224-2130.json", "application/json",
                0, marker, trashed = false
            )
        )
        assertFalse(
            DriveBackupCore.isImportable(
                "holiday-photo.json", "application/json",
                1234, marker, trashed = false
            )
        )
        assertFalse(
            DriveBackupCore.isImportable(
                "lephono-backup-20261224-2130.json", "image/png",
                1234, marker, trashed = false
            )
        )
    }

    @Test
    fun driveIntegrityAndDuplicateAndConflict() {
        val bytes = "backup-bytes".toByteArray()
        val sha = DriveBackupCore.sha256Hex(bytes)
        assertEquals(
            DriveBackupCore.Integrity.OK,
            DriveBackupCore.integrity(bytes, sha)
        )
        assertEquals(
            DriveBackupCore.Integrity.MISMATCH,
            DriveBackupCore.integrity("tampered".toByteArray(), sha)
        )
        assertEquals(
            DriveBackupCore.Integrity.NO_STORED_HASH,
            DriveBackupCore.integrity(bytes, null)
        )
        assertTrue(DriveBackupCore.alreadyUploaded(sha, listOf("x", sha)))
        assertFalse(DriveBackupCore.alreadyUploaded(sha, listOf("x")))
        assertEquals(
            DriveBackupCore.RestoreConflict.OLDER_THAN_LAST_BACKUP,
            DriveBackupCore.restoreConflict(100, 200)
        )
        assertEquals(
            DriveBackupCore.RestoreConflict.UNKNOWN_AGE,
            DriveBackupCore.restoreConflict(0, 200)
        )
        assertEquals(
            DriveBackupCore.RestoreConflict.NONE,
            DriveBackupCore.restoreConflict(300, 200)
        )
        assertEquals(
            "lephono-backup-20261224-2130.json",
            DriveBackupCore.fileName("20261224-2130")
        )
    }

    @Test
    fun backupInspectionDistinguishesTooNewAndNotABackup() {
        assertEquals(
            Backup.Inspection.NOT_A_BACKUP, Backup.inspect("not json")
        )
        assertEquals(
            Backup.Inspection.NOT_A_BACKUP,
            Backup.inspect("""{"format":"other","version":1}""")
        )
        assertEquals(
            Backup.Inspection.TOO_NEW,
            Backup.inspect(
                """{"format":"lephono-backup","version":99,"settings":{}}"""
            )
        )
        // A too-new backup parses to nothing: never half-applied.
        assertTrue(
            Backup.parse(
                """{"format":"lephono-backup","version":99,"settings":{}}"""
            ).isEmpty
        )
        val ok = Backup.export(
            com.lephono.bisto.core.Settings(),
            emptyMap(), emptyList(), emptyMap()
        )
        assertEquals(Backup.Inspection.OK, Backup.inspect(ok))
        val restored = Backup.parse(ok)
        assertEquals(Backup.FORMAT_VERSION, restored.version)
        assertTrue(restored.exportedAt > 0)
    }

    // ---- Items 10/11: SIM badges + manual number ----------------------------

    @Test
    fun badgeLabelCatalogueAndCodecRoundTrip() {
        for (label in listOf(
            "SIM", "eSIM", "Dual", "2G", "3G", "4G", "5G", "LTE", "VoLTE",
            "Calls", "Data", "Internet", "Personal", "Work", "Travel"
        )) {
            assertTrue(label, SimBadges.isValidLabel(label))
        }
        assertEquals("eSIM", SimBadges.normalizeLabel(" esim "))
        assertEquals("", SimBadges.normalizeLabel("Banana"))
        val identity = SimIdentity(
            key = "sub:1:vodafone", subId = 1, carrier = "Vodafone",
            manualNumber = "01012345678", badgeShape = "star",
            badgeLabel = "Work", badgeColor = 123
        )
        val decoded = SimIdentitiesCodec.decode(
            SimIdentitiesCodec.encode(listOf(identity))
        ).single()
        assertEquals(identity, decoded)
        // An old 11-field line (no badge label) still decodes.
        val oldLine = SimIdentitiesCodec.encode(listOf(identity))
            .substringBeforeLast('\t')
        assertEquals(
            "",
            SimIdentitiesCodec.decode(oldLine).single().badgeLabel
        )
        assertEquals("eSIM", SimBadges.detectedLabel(true, 1))
        assertEquals("Dual", SimBadges.detectedLabel(false, 2))
        assertEquals("", SimBadges.detectedLabel(false, 1))
        assertEquals("2G", SimNetworkLabel.of(2))
        assertEquals("3G", SimNetworkLabel.of(10))
        assertEquals("LTE", SimNetworkLabel.of(13))
        assertEquals("5G", SimNetworkLabel.of(20))
        assertEquals("", SimNetworkLabel.of(0))
        assertEquals("", SimNetworkLabel.of(18))
    }

    @Test
    fun manualNumberWinsAndIsNeverBlankedByRestore() {
        assertEquals(
            SimManualNumber.Source.MANUAL,
            SimManualNumber.effective("01012345678", "01199999999").source
        )
        assertEquals(
            "01012345678",
            SimManualNumber.effective("01012345678", "01199999999").number
        )
        assertEquals(
            SimManualNumber.Source.OS,
            SimManualNumber.effective("", "01199999999").source
        )
        assertEquals(
            SimManualNumber.Source.NONE,
            SimManualNumber.effective("", "").source
        )
        assertTrue(SimManualNumber.isValid(""))
        assertTrue(SimManualNumber.isValid("+20 101 234 5678"))
        assertTrue(SimManualNumber.isValid("٠١٠١٢٣٤٥٦٧٨"))
        assertFalse(SimManualNumber.isValid("call me"))
        assertFalse(SimManualNumber.isValid("123"))
        assertFalse(SimManualNumber.isValid("0101234567890123456"))

        val existing = SimIdentity(
            key = "k", manualNumber = "01012345678", badgeLabel = "Work"
        )
        val restoredBlank = SimIdentity(key = "k", displayName = "New name")
        val merged = SimManualNumber.mergeRestored(existing, restoredBlank)
        assertEquals("01012345678", merged.manualNumber)
        assertEquals("Work", merged.badgeLabel)
        assertEquals("New name", merged.displayName)
        val restoredNew = SimIdentity(
            key = "k", manualNumber = "01555555555", badgeLabel = "Travel"
        )
        assertEquals(
            "01555555555",
            SimManualNumber.mergeRestored(existing, restoredNew).manualNumber
        )
    }

    // ---- Item 12: phone / USSD detection ------------------------------------

    private fun only(text: String, kind: SmartKind) =
        SmartTextRecognizer.recognize(text).filter { it.kind == kind }
            .also { assertEquals("one $kind in <$text>: $it", 1, it.size) }
            .single()

    private fun none(text: String, kind: SmartKind) {
        val spans = SmartTextRecognizer.recognize(text)
            .filter { it.kind == kind }
        assertTrue("no $kind in <$text>: $spans", spans.isEmpty())
    }

    @Test
    fun phoneSeparatorsLocalAndInternational() {
        assertEquals(
            "+201012345678",
            only("Call 010/1234/5678", SmartKind.PHONE).normalized
        )
        assertEquals(
            "+201012345678",
            only("Call 010\u00A01234\u00A05678", SmartKind.PHONE).normalized
        )
        assertEquals(
            "+201012345678",
            only("Call (+20) 101 234 5678", SmartKind.PHONE).normalized
        )
        assertEquals(
            "+201012345678",
            only("Call +20 (0)101 234 5678", SmartKind.PHONE).normalized
        )
        assertEquals(
            "+201012345678",
            only("اتصل على ٠١٠-١٢٣٤-٥٦٧٨", SmartKind.PHONE).normalized
        )
        assertEquals(
            "+201012345678",
            only("Call ０１０１２３４５６７８", SmartKind.PHONE).normalized
        )
        // Context-gated short hotline, Arabic and English.
        assertEquals(
            "19999",
            only("الخط الساخن ١٩٩٩٩", SmartKind.PHONE).normalized
        )
        assertEquals(
            "19999",
            only("hotline 19999", SmartKind.PHONE).normalized
        )
        none("Room 19999", SmartKind.PHONE)
        // A code before ", call …" is not a hotline: the label must
        // precede the digits.
        none("code 123456, call us", SmartKind.PHONE)
        none("Price 19999 EGP", SmartKind.PHONE)
    }

    @Test
    fun phoneVersusDatesAndOrders() {
        none("Meeting 24/12/2026", SmartKind.PHONE)
        none("Meeting 2026-12-24", SmartKind.PHONE)
        // Explicit order label: the digits are the order's, not a phone.
        none("Order number: 01012345678", SmartKind.PHONE)
        none("رقم الطلب ٠١٠١٢٣٤٥٦٧٨", SmartKind.PHONE)
        none("Invoice no 01112345678", SmartKind.PHONE)
        // But a nearer call word keeps it a phone.
        assertEquals(
            "+201012345678",
            only(
                "Your order arrives today, call 01012345678",
                SmartKind.PHONE
            ).normalized
        )
        assertEquals(
            "+201012345678",
            only("اتصل على 01012345678 بخصوص الطلب", SmartKind.PHONE)
                .normalized
        )
    }

    @Test
    fun ussdSpacedArabicAndFullwidth() {
        assertEquals(
            "*100#", only("Dial * 100 # now", SmartKind.USSD).normalized
        )
        assertEquals(
            "*123*1#", only("اشحن *123 *1#", SmartKind.USSD).normalized
        )
        assertEquals(
            "*100#", only("اتصل بـ ＊١٠٠＃", SmartKind.USSD).normalized
        )
        assertEquals("*100#", Phones.ussdCode("＊１００＃"))
        assertEquals("*100#", Phones.ussdCode("* 100 #"))
        assertEquals("*100#", Phones.ussdCode("*\u00A0100\u202F#"))
        assertEquals("1", Phones.ussdReply("１"))
        assertTrue(Phones.isCode("＊100"))
        assertEquals("+201012345678", Phones.normalize("＋20 101 234 5678"))
        // Still not codes: no closing #, multiplication, bare price.
        none("Dial *100 for balance", SmartKind.USSD)
        none("2 * 100 # items", SmartKind.USSD)
    }
}
