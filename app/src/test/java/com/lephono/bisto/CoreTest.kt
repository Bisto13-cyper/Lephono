package com.lephono.bisto

import com.lephono.bisto.core.CallRow
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.PhoneRow
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.Search
import com.lephono.bisto.core.T9
import org.junit.Assert.assertEquals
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
