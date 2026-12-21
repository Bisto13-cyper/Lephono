package com.lephono.bisto

import com.lephono.bisto.core.AccentColor
import com.lephono.bisto.core.CallRow
import com.lephono.bisto.core.CodeEntry
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.PhoneRow
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.Search
import com.lephono.bisto.core.Settings
import com.lephono.bisto.core.SmsThread
import com.lephono.bisto.core.T9
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhonesTest {

    @Test
    fun localEgyptianNumberGetsTheCountryCode() {
        assertEquals("+201012345678", Phones.normalize("01012345678"))
    }

    @Test
    fun internationalNumberIsKept() {
        assertEquals("+201012345678", Phones.normalize("+20 101 234 5678"))
    }

    @Test
    fun doubleZeroBecomesPlus() {
        assertEquals("+201012345678", Phones.normalize("00201012345678"))
    }

    @Test
    fun tailIsTheLastSevenDigits() {
        assertEquals("2345678", Phones.tail("+201012345678"))
    }

    @Test
    fun ussdIsRecognised() {
        assertTrue(Phones.isCode("*100#"))
        assertTrue(Phones.isCode("#31#"))
    }
}

class T9Test {

    @Test
    fun latinNameGetsALatinKey() {
        assertEquals("52952", T9.latinKey("Layla"))
    }

    @Test
    fun arabicNameGetsAnArabicKey() {
        assertEquals("7979", T9.arabicKey("ليلى"))
    }

    @Test
    fun alefFormsNormaliseToOneKey() {
        assertEquals(T9.arabicKey("احمد"), T9.arabicKey("أحمد"))
    }

    @Test
    fun taMarbutaAndHaAgree() {
        assertEquals(T9.arabicKey("فاطمه"), T9.arabicKey("فاطمة"))
    }

    @Test
    fun transliterationMeetsTheLatinKey() {
        val keys = T9.keysFor("احمد")
        assertTrue(keys.contains("2384"))
    }
}

class SearchTest {

    private fun contact(name: String, number: String): Contact {
        val row = PhoneRow(number, Phones.normalize(number), 2, "")
        return Contact(
            id = name.hashCode().toLong(),
            lookupKey = name,
            name = name,
            numbers = listOf(row),
            starred = false,
            photoUri = null,
            groupIds = emptyList(),
            sortKey = T9.normalizeName(name),
            keys = T9.keysFor(name)
        )
    }

    @Test
    fun digitsFindAContactByKey() {
        val list = listOf(contact("Layla", "01012345678"))
        assertEquals(1, Search.contacts(list, "529").size)
    }

    @Test
    fun digitsFindAContactByNumberTail() {
        val list = listOf(contact("Layla", "01012345678"))
        assertEquals(1, Search.contacts(list, "5678").size)
    }

    @Test
    fun arabicLettersFindAnArabicName() {
        val list = listOf(contact("محمد", "01098765432"))
        assertEquals(1, Search.contacts(list, "محمد").size)
    }

    @Test
    fun anEmptyQueryReturnsEverything() {
        val list = listOf(contact("A", "0101"), contact("B", "0102"))
        assertEquals(2, Search.contacts(list, "").size)
    }

    @Test
    fun callsFilterByDigits() {
        val rows = listOf(
            CallRow(1, "01012345678", null, 0, 0, 1, false, Phones.normalize("01012345678"))
        )
        assertEquals(1, Search.calls(rows, "5678").size)
    }
}

class PhonesEdgeTest {

    @Test
    fun arabicIndicDigitsBecomeAscii() {
        assertEquals("010123", Phones.digits("٠١٠١٢٣"))
    }

    @Test
    fun persianDigitsBecomeAscii() {
        assertEquals("0123", Phones.digits("۰۱۲۳"))
    }

    @Test
    fun digitsDropsPunctuationAndPlus() {
        assertEquals("20101234", Phones.digits("+20 (101) 234"))
        assertEquals("", Phones.digits("no digits"))
    }

    @Test
    fun normalizeEmptyAndBlank() {
        assertEquals("", Phones.normalize(""))
        assertEquals("", Phones.normalize("   "))
        assertEquals("", Phones.normalize("abc"))
    }

    @Test
    fun normalizeShortNumberIsLeftAlone() {
        assertEquals("12345", Phones.normalize("12345"))
    }

    @Test
    fun normalizeTenDigitsGetsCountryCode() {
        assertEquals("+201012345678", Phones.normalize("1012345678"))
    }

    @Test
    fun normalizeArabicTypedNumber() {
        assertEquals("+201012345678", Phones.normalize("٠١٠١٢٣٤٥٦٧٨"))
    }

    @Test
    fun tailShorterThanNIsWholeNumber() {
        assertEquals("123", Phones.tail("123"))
        assertEquals("", Phones.tail(""))
        assertEquals("5678", Phones.tail("+201012345678", 4))
    }

    @Test
    fun isCodeRejectsPlainNumbers() {
        assertFalse(Phones.isCode("01012345678"))
        assertFalse(Phones.isCode(""))
        assertTrue(Phones.isCode(" *100# "))
    }

    @Test
    fun formatGroupsLocalNumber() {
        assertEquals("010 1234 5678", Phones.format("01012345678"))
        assertEquals("010 1234 5678", Phones.format("010 1234 5678"))
    }

    @Test
    fun formatLeavesCodesAndShortNumbersAlone() {
        assertEquals("*100#", Phones.format("*100#"))
        assertEquals("12345", Phones.format("12345"))
        assertEquals("", Phones.format(""))
    }
}

class T9EdgeTest {

    @Test
    fun latinKeyIsCaseInsensitiveAndSkipsPunctuation() {
        assertEquals("52952", T9.latinKey("LAYLA"))
        assertEquals("62795263", T9.latinKey("Mary-Jane"))
        assertEquals("", T9.latinKey("123"))
        assertEquals("", T9.latinKey(""))
    }

    @Test
    fun germanUmlautsFoldToBaseLetters() {
        assertEquals("muller", T9.normalizeName("Müller"))
        assertEquals("685537", T9.latinKey("Müller"))
        assertEquals(T9.latinKey("Strasse"), T9.latinKey("Straße"))
    }

    @Test
    fun arabicKeyIgnoresDiacriticsAndTatweel() {
        assertEquals("8384", T9.arabicKey("محمد"))
        assertEquals("8384", T9.arabicKey("مُحَمَّد"))
        assertEquals("8384", T9.arabicKey("محمــد"))
    }

    @Test
    fun normalizeNameFoldsArabicVariants() {
        assertEquals("احمد", T9.normalizeName("أحمد"))
        assertEquals("فاطمه", T9.normalizeName("فاطمة"))
        assertEquals("علي", T9.normalizeName("على"))
        assertEquals("ahmed", T9.normalizeName("  Ahmed  "))
        assertEquals("obrien", T9.normalizeName("O'Brien"))
    }

    @Test
    fun keysForDeduplicatesAndDropsEmpties() {
        assertEquals(listOf("52952"), T9.keysFor("Layla"))
        assertEquals(listOf("8384", "6463"), T9.keysFor("محمد"))
        assertTrue(T9.keysFor("").isEmpty())
        assertTrue(T9.keysFor("123").isEmpty())
    }
}

class SearchEdgeTest {

    private fun contact(name: String, number: String): Contact {
        val row = PhoneRow(number, Phones.normalize(number), 2, "")
        return Contact(
            id = name.hashCode().toLong(),
            lookupKey = name,
            name = name,
            numbers = listOf(row),
            starred = false,
            photoUri = null,
            groupIds = emptyList(),
            sortKey = T9.normalizeName(name),
            keys = T9.keysFor(name)
        )
    }

    @Test
    fun isDigitsBasics() {
        assertTrue(Search.isDigits("123"))
        assertFalse(Search.isDigits(""))
        assertFalse(Search.isDigits("12a"))
    }

    @Test
    fun arabicIndicDigitsFindAContactByKey() {
        val list = listOf(contact("Layla", "01012345678"))
        assertEquals(1, Search.contacts(list, "٥٢٩").size)
    }

    @Test
    fun digitQueryMatchesKeyPrefixNotSubstring() {
        val list = listOf(contact("Layla", "01012345678"))
        assertTrue(Search.contacts(list, "295").isEmpty())
    }

    @Test
    fun textQueryIsCaseInsensitiveSubstring() {
        val list = listOf(contact("Layla", "01012345678"), contact("Omar", "01098765432"))
        assertEquals(1, Search.contacts(list, "LAY").size)
        assertEquals(1, Search.contacts(list, "ayla").size)
        assertTrue(Search.contacts(list, "zzz").isEmpty())
    }

    @Test
    fun germanNameFoundWithoutUmlaut() {
        val list = listOf(contact("Müller", "01012345678"))
        assertEquals(1, Search.contacts(list, "muller").size)
        assertEquals(1, Search.contacts(list, "685").size)
    }

    @Test
    fun callsFilterByNameAndEmptyQuery() {
        val rows = listOf(
            CallRow(1, "01012345678", "Layla", 0, 0, 1, false, Phones.normalize("01012345678")),
            CallRow(2, "01098765432", null, 0, 0, 2, false, Phones.normalize("01098765432"))
        )
        assertEquals(1, Search.calls(rows, "lay").size)
        assertEquals(2, Search.calls(rows, "").size)
        assertTrue(Search.calls(rows, "zzz").isEmpty())
    }

    @Test
    fun codesFilterByLabelPayloadAndNote() {
        val codes = listOf(
            CodeEntry(1, "Balance", CodeEntry.KIND_USSD, "*100#", "carrier", 0, 0, 0),
            CodeEntry(2, "Door", CodeEntry.KIND_DOOR, "4411", "", 0, 0, 0)
        )
        assertEquals(1, Search.codes(codes, "bal").size)
        assertEquals(1, Search.codes(codes, "*100").size)
        assertEquals(1, Search.codes(codes, "carrier").size)
        assertEquals(2, Search.codes(codes, "").size)
        assertTrue(Search.codes(codes, "zzz").isEmpty())
    }

    @Test
    fun threadsFilterByNameSnippetAndAddress() {
        val threads = listOf(
            SmsThread(1, "01012345678", "see you at home", 0, 3, "Layla"),
            SmsThread(2, "01098765432", "your code is 4411", 0, 1, null)
        )
        assertEquals(1, Search.threads(threads, "lay").size)
        assertEquals(1, Search.threads(threads, "4411").size)
        assertEquals(1, Search.threads(threads, "9876").size)
        assertEquals(2, Search.threads(threads, "").size)
    }
}

class ModelsTest {

    private fun contact(name: String, numbers: List<PhoneRow> = emptyList()): Contact =
        Contact(1, "k", name, numbers, false, null, emptyList(), "", emptyList())

    @Test
    fun initialsFromFirstTwoWords() {
        assertEquals("LA", contact("Layla Ahmed").initials)
        assertEquals("L", contact("Layla").initials)
        assertEquals("LA", contact("  Layla   Ahmed ").initials)
        assertEquals("#", contact("").initials)
    }

    @Test
    fun primaryIsFirstNumberOrNull() {
        val row = PhoneRow("0101", "+200101", 2, "")
        assertEquals(row, contact("A", listOf(row)).primary)
        assertNull(contact("A").primary)
    }
}

class SettingsTest {

    @Test
    fun defaultsFollowSystemLanguageAndFirstAccent() {
        val s = Settings()
        assertEquals(Settings.LANG_SYSTEM, s.language)
        assertEquals(0, s.accent)
        assertEquals(0, s.customAccent)
    }

    @Test
    fun themeForFallsBackToAppTheme() {
        val s = Settings(theme = Settings.THEME_DARK, tabThemes = mapOf("phone" to Settings.THEME_LIGHT))
        assertEquals(Settings.THEME_LIGHT, s.themeFor("phone"))
        assertEquals(Settings.THEME_DARK, s.themeFor("contacts"))
    }

    @Test
    fun sanitizedLanguageAcceptsKnownAndRejectsRest() {
        assertEquals("de", Settings.sanitizedLanguage("de"))
        assertEquals("ar", Settings.sanitizedLanguage("ar"))
        assertEquals("en", Settings.sanitizedLanguage("en"))
        assertEquals(Settings.LANG_SYSTEM, Settings.sanitizedLanguage("system"))
        assertEquals(Settings.LANG_SYSTEM, Settings.sanitizedLanguage("fr"))
        assertEquals(Settings.LANG_SYSTEM, Settings.sanitizedLanguage("DE"))
        assertEquals(Settings.LANG_SYSTEM, Settings.sanitizedLanguage(null))
        assertEquals(Settings.LANG_SYSTEM, Settings.sanitizedLanguage(""))
    }
}

class AccentColorTest {

    @Test
    fun parsesSixDigitHexWithAndWithoutHash() {
        assertEquals(0xFFFF8800.toInt(), AccentColor.parseHex("#FF8800"))
        assertEquals(0xFFFF8800.toInt(), AccentColor.parseHex("FF8800"))
        assertEquals(0xFFFF8800.toInt(), AccentColor.parseHex("  #ff8800 "))
    }

    @Test
    fun parsesEightDigitHexForcingOpaqueAlpha() {
        // A transparent custom colour saved fine but rendered invisible.
        assertEquals(0xFFFF8800.toInt(), AccentColor.parseHex("#80FF8800"))
        assertEquals(0xFFFF8800.toInt(), AccentColor.parseHex("#00FF8800"))
    }

    @Test
    fun parsesThreeDigitShorthand() {
        assertEquals(0xFFFF8800.toInt(), AccentColor.parseHex("#F80"))
    }

    @Test
    fun rejectsInvalidHex() {
        assertNull(AccentColor.parseHex(""))
                assertNull(AccentColor.parseHex("#FF88000"))
        assertNull(AccentColor.parseHex("#GGGGGG"))
        assertNull(AccentColor.parseHex("##FF8800"))
    }

    @Test
    fun formatsAndRoundTrips() {
        assertEquals("#FF8800", AccentColor.formatHex(0xFFFF8800.toInt()))
        assertEquals("#000000", AccentColor.formatHex(0))
        val parsed = AccentColor.parseHex("#1A2B3C")
        assertEquals("#1A2B3C", AccentColor.formatHex(parsed!!))
    }
}
