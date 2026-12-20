package com.lephono.bisto

import com.lephono.bisto.core.CallRow
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.NumberKnowledge
import com.lephono.bisto.core.PhoneRow
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.SmartSearch
import com.lephono.bisto.core.T9
import com.lephono.bisto.data.CallExtras
import com.lephono.bisto.data.Mark
import com.lephono.bisto.data.PostCall
import com.lephono.bisto.data.TimedNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NumberKnowledgeEgyptTest {

    @Test
    fun egyptMobileCarriers() {
        assertEquals("Vodafone Egypt", NumberKnowledge.analyze("01024681357").carrier)
        assertEquals("e& Egypt (Etisalat)", NumberKnowledge.analyze("01124681357").carrier)
        assertEquals("Orange Egypt", NumberKnowledge.analyze("01224681357").carrier)
        assertEquals("WE", NumberKnowledge.analyze("01524681357").carrier)
    }

    @Test
    fun egyptMobileInInternationalAndArabicDigitForms() {
        val intl = NumberKnowledge.analyze("+20 122 468 1357")
        assertEquals("Egypt", intl.country)
        assertEquals("Orange Egypt", intl.carrier)
        assertEquals(NumberKnowledge.KIND_MOBILE, intl.kind)
        assertEquals("012", intl.prefix)
        assertEquals(0, intl.riskScore)

        val arabic = NumberKnowledge.analyze("٠١٠٢٤٦٨١٣٥٧")
        assertEquals("Vodafone Egypt", arabic.carrier)
    }

    @Test
    fun egyptLandlineRegions() {
        val cairo = NumberKnowledge.analyze("0224681357")
        assertEquals(NumberKnowledge.KIND_LANDLINE, cairo.kind)
        assertEquals("Cairo/Giza", cairo.region)
        assertEquals("02", cairo.prefix)

        assertEquals("Alexandria", NumberKnowledge.analyze("034681357").region)
        assertEquals("Hurghada/Red Sea", NumberKnowledge.analyze("065246813").region)
        assertEquals("Luxor", NumberKnowledge.analyze("095246813").region)
        assertEquals("Aswan", NumberKnowledge.analyze("+2097246813").region)
    }

    @Test
    fun tollFreePremiumAndShortCodes() {
        val tollFree = NumberKnowledge.analyze("08002468135")
        assertEquals(NumberKnowledge.KIND_TOLLFREE, tollFree.kind)
        assertEquals(0, tollFree.riskScore)

        val premium = NumberKnowledge.analyze("0900246813")
        assertEquals(NumberKnowledge.KIND_PREMIUM, premium.kind)
        assertTrue(premium.riskReasons.contains(NumberKnowledge.REASON_PREMIUM))
        assertTrue(premium.riskScore >= 50)

        val short = NumberKnowledge.analyze("19777")
        assertEquals(NumberKnowledge.KIND_SHORT, short.kind)
        assertTrue(short.riskReasons.contains(NumberKnowledge.REASON_SHORT))
    }

    @Test
    fun privateAndSenderId() {
        for (raw in listOf("", "-1", "private", "withheld")) {
            val info = NumberKnowledge.analyze(raw)
            assertEquals(raw, NumberKnowledge.KIND_PRIVATE, info.kind)
            assertTrue(info.riskReasons.contains(NumberKnowledge.REASON_PRIVATE))
        }
        val sender = NumberKnowledge.analyze("Vodafone")
        assertEquals(NumberKnowledge.KIND_UNKNOWN, sender.kind)
        assertEquals(0, sender.riskScore)
    }

    @Test
    fun invalidEgyptLengthIsFlagged() {
        val info = NumberKnowledge.analyze("0102468135") // 10 digits, mobile is 11
        assertEquals(NumberKnowledge.KIND_MOBILE, info.kind)
        assertTrue(info.riskReasons.contains(NumberKnowledge.REASON_INVALID_LENGTH))
        assertTrue(info.riskScore > 0)
    }
}

class NumberKnowledgeRiskTest {

    @Test
    fun repeatedAndSequentialDigits() {
        val repeated = NumberKnowledge.analyze("01011111111")
        assertTrue(repeated.riskReasons.contains(NumberKnowledge.REASON_REPEATED))

        val sequential = NumberKnowledge.analyze("01012345678")
        assertTrue(sequential.riskReasons.contains(NumberKnowledge.REASON_SEQUENTIAL))

        val ordinary = NumberKnowledge.analyze("01024681357")
        assertEquals(0, ordinary.riskScore)
        assertTrue(ordinary.riskReasons.isEmpty())
    }

    @Test
    fun manyMissedAndFrequentUnknown() {
        val missed = NumberKnowledge.analyze(
            "01024681357", callCount = 4, missedCount = 4
        )
        assertTrue(missed.riskReasons.contains(NumberKnowledge.REASON_MANY_MISSED))

        val frequent = NumberKnowledge.analyze("01024681357", callCount = 6)
        assertTrue(
            frequent.riskReasons.contains(NumberKnowledge.REASON_FREQUENT_UNKNOWN)
        )
    }

    @Test
    fun knownContactSuppressesUnknownHeuristicsAndCapsScore() {
        val frequent = NumberKnowledge.analyze(
            "01024681357", knownContact = true, callCount = 9, missedCount = 9
        )
        assertEquals(0, frequent.riskScore)
        assertTrue(frequent.riskReasons.isEmpty())

        val premium = NumberKnowledge.analyze("0900246813", knownContact = true)
        assertTrue(premium.riskReasons.contains(NumberKnowledge.REASON_PREMIUM))
        assertTrue(premium.riskScore <= 15)
    }

    @Test
    fun scoreIsClamped() {
        val info = NumberKnowledge.analyze(
            "0900246813", callCount = 10, missedCount = 10
        )
        assertEquals(100, info.riskScore)
    }

    @Test
    fun internationalCountriesAndKinds() {
        val saudi = NumberKnowledge.analyze("+966512468135")
        assertEquals("Saudi Arabia", saudi.country)
        assertEquals(NumberKnowledge.KIND_MOBILE, saudi.kind)
        assertEquals("+966", saudi.prefix)
        assertTrue(
            saudi.riskReasons.contains(NumberKnowledge.REASON_UNKNOWN_INTERNATIONAL)
        )

        val knownSaudi = NumberKnowledge.analyze("+966512468135", knownContact = true)
        assertEquals(0, knownSaudi.riskScore)

        val germany = NumberKnowledge.analyze("+4917124681357")
        assertEquals("Germany", germany.country)
        assertEquals(NumberKnowledge.KIND_MOBILE, germany.kind)

        val ukPremium = NumberKnowledge.analyze("+449082468135")
        assertEquals("United Kingdom", ukPremium.country)
        assertEquals(NumberKnowledge.KIND_PREMIUM, ukPremium.kind)
        assertTrue(ukPremium.riskScore >= 70)
    }

    @Test
    fun unrecognisedCountryCodeScoresHigher() {
        val info = NumberKnowledge.analyze("+999246813579")
        assertEquals("", info.country)
        assertTrue(
            info.riskReasons.contains(NumberKnowledge.REASON_UNKNOWN_INTERNATIONAL)
        )
        assertTrue(info.riskScore >= 35)
    }
}

class SmartSearchTest {

    private val base = 1_700_000_000_000L

    private fun contact(name: String, number: String, lookup: String = name): Contact {
        val row = PhoneRow(number, Phones.normalize(number), 2, "")
        return Contact(
            id = lookup.hashCode().toLong(),
            lookupKey = lookup,
            name = name,
            numbers = listOf(row),
            starred = false,
            photoUri = null,
            groupIds = emptyList(),
            sortKey = T9.normalizeName(name),
            keys = T9.keysFor(name)
        )
    }

    private fun call(
        id: Long,
        number: String,
        name: String?,
        daysAgo: Long = 0,
        type: Int = 1
    ): CallRow = CallRow(
        id = id,
        number = number,
        name = name,
        date = base - daysAgo * 86_400_000L,
        duration = 60,
        type = type,
        isNew = false,
        normalized = Phones.normalize(number)
    )

    @Test
    fun exactNumberBeatsEverythingAndKeepsContactAndRecent() {
        val contacts = listOf(contact("Layla", "01024681357"))
        val calls = listOf(call(1, "01024681357", "Layla"))
        val hits = SmartSearch.search("01024681357", contacts, calls, emptyList())
        assertEquals(SmartSearch.Kind.CONTACT, hits[0].kind)
        assertEquals("Layla", hits[0].title)
        assertTrue(hits[0].score >= 1000)
        assertTrue(hits.any { it.kind == SmartSearch.Kind.RECENT })
        // A known number is never also "unknown".
        assertFalse(hits.any { it.kind == SmartSearch.Kind.UNKNOWN })
    }

    @Test
    fun t9NamePrefixBeatsNumberContains() {
        val contacts = listOf(
            contact("Layla", "01024681357"),
            contact("Zed", "01052924681") // number contains 529, name does not
        )
        val hits = SmartSearch.search("529", contacts, emptyList(), emptyList())
        assertEquals("Layla", hits[0].title)
        assertEquals("Zed", hits[1].title)
        assertTrue(hits[0].score > hits[1].score)
    }

    @Test
    fun namePrefixBeatsNameContains() {
        val contacts = listOf(contact("Layla", "01024681357"))
        val prefix = SmartSearch.search("lay", contacts, emptyList(), emptyList())
        val contains = SmartSearch.search("ayla", contacts, emptyList(), emptyList())
        assertEquals(1, prefix.size)
        assertEquals(1, contains.size)
        assertTrue(prefix[0].score > contains[0].score)
    }

    @Test
    fun arabicNameByTextAndByT9Digits() {
        val contacts = listOf(contact("محمد", "01098765432"))
        assertEquals(
            1, SmartSearch.search("محمد", contacts, emptyList(), emptyList()).size
        )
        val byDigits = SmartSearch.search("8384", contacts, emptyList(), emptyList())
        assertEquals(1, byDigits.size)
        assertEquals("محمد", byDigits[0].title)
    }

    @Test
    fun unknownNumbersAreGroupedWithCount() {
        val calls = listOf(
            call(1, "01599998888", null, daysAgo = 2, type = 3),
            call(2, "01599998888", "", daysAgo = 1, type = 3),
            call(3, "01599998888", null, daysAgo = 0, type = 3),
            call(4, "01024681357", "Layla")
        )
        val hits = SmartSearch.search("9999", emptyList(), calls, emptyList())
        val unknown = hits.filter { it.kind == SmartSearch.Kind.UNKNOWN }
        assertEquals(1, unknown.size)
        assertEquals("01599998888", unknown[0].title)
        assertEquals("×3", unknown[0].subtitle)
    }

    @Test
    fun unnamedRowOfKnownNumberIsNotUnknown() {
        val contacts = listOf(contact("Layla", "01024681357"))
        val calls = listOf(call(1, "01024681357", null))
        val hits = SmartSearch.search("468135", contacts, calls, emptyList())
        assertFalse(hits.any { it.kind == SmartSearch.Kind.UNKNOWN })
        assertTrue(hits.any { it.kind == SmartSearch.Kind.CONTACT })
        assertTrue(hits.any { it.kind == SmartSearch.Kind.RECENT })
    }

    @Test
    fun noteTextMatchesAndRanksBelowNameMatches() {
        val contacts = listOf(contact("Rent Office", "0224681357"))
        val calls = listOf(call(7, "01024681357", "Layla"))
        val notes = listOf(7L to "Ask about the rent tomorrow")
        val hits = SmartSearch.search("rent", contacts, calls, notes)
        assertEquals(SmartSearch.Kind.CONTACT, hits[0].kind)
        val note = hits.first { it.kind == SmartSearch.Kind.NOTE }
        assertEquals(7L, note.callId)
        assertEquals("01024681357", note.number)
        assertTrue(note.subtitle.contains("rent"))
        assertTrue(hits[0].score > note.score)
    }

    @Test
    fun severalNotesOnOneCallAndUnmappedTimedNote() {
        val calls = listOf(call(7, "01024681357", "Layla"))
        val notes = listOf(
            7L to "rent is due",
            7L to "rent paid in cash",
            7L to "rent is due",
            -2L to "rent from a timed note"
        )
        val hits = SmartSearch.search(
            "rent", emptyList(), calls, notes,
            noteNumbers = mapOf(-2L to "01224681357")
        ).filter { it.kind == SmartSearch.Kind.NOTE }
        // Exact duplicate collapses; distinct notes on one call do not.
        assertEquals(3, hits.size)
        val unmapped = hits.first { it.callId == -2L }
        assertEquals("01224681357", unmapped.number)
        assertEquals("01224681357", unmapped.title)
    }

    @Test
    fun duplicateContactsCollapseWithinKind() {
        val contacts = listOf(
            contact("Layla", "01024681357", lookup = "same"),
            contact("Layla", "01024681357", lookup = "same")
        )
        val hits = SmartSearch.search("layla", contacts, emptyList(), emptyList())
        assertEquals(1, hits.count { it.kind == SmartSearch.Kind.CONTACT })
    }

    @Test
    fun emptyQueryReturnsGroupedRecentsAndLimitApplies() {
        val calls = listOf(
            call(1, "01024681357", "Layla", daysAgo = 3),
            call(2, "01024681357", "Layla", daysAgo = 1),
            call(3, "01224681357", "Omar", daysAgo = 0),
            call(4, "01599998888", null, daysAgo = 2)
        )
        val hits = SmartSearch.search("", emptyList(), calls, emptyList())
        assertEquals(3, hits.size)
        assertTrue(hits.all { it.kind == SmartSearch.Kind.RECENT })
        assertEquals("Omar", hits[0].title)

        assertEquals(
            2, SmartSearch.search("", emptyList(), calls, emptyList(), limit = 2).size
        )
        assertTrue(
            SmartSearch.search("layla", emptyList(), calls, emptyList(), limit = 0)
                .isEmpty()
        )
    }

    @Test
    fun recentFrequencyAndRecencyBreakTies() {
        val calls = listOf(
            call(1, "01011112222", null, daysAgo = 60),
            call(2, "01233334444", null, daysAgo = 0),
            call(3, "01233334444", null, daysAgo = 0),
            call(4, "01233334444", null, daysAgo = 1)
        )
        // Both numbers contain "2222"/"4444" only via their own digits; use a
        // shared fragment: both contain "1111"? No — search the empty-query
        // recents instead, where history bonus is the ranking.
        val hits = SmartSearch.search("", emptyList(), calls, emptyList())
        assertEquals("01233334444", hits[0].number)
    }
}

class CallExtrasJsonTest {

    @Test
    fun marksRoundTripThroughJson() {
        val marks = listOf(
            Mark(
                id = "m1",
                number = "01024681357",
                callStart = 1_700_000_000_000L,
                offsetSec = 95,
                createdAt = 1_700_000_100_000L,
                label = "قال \"تمام\"\nواتفقنا \\ على السعر",
                recordingPath = "/storage/emulated/0/Lephono/rec 1.m4a"
            ),
            Mark("m2", "+201224681357", 1_700_000_000_000L, 0, 1L, "", "")
        )
        assertEquals(marks, CallExtras.decodeMarks(CallExtras.encodeMarks(marks)))
    }

    @Test
    fun notesRoundTripThroughJson() {
        val notes = listOf(
            TimedNote(
                id = "n1",
                number = "01024681357",
                callStart = 1_700_000_000_000L,
                offsetSec = 42,
                createdAt = 1_700_000_050_000L,
                text = "Tab\tand emoji 🙂 and \"quotes\"",
                simLabel = "SIM 1",
                durationSoFarSec = 42
            )
        )
        assertEquals(notes, CallExtras.decodeNotes(CallExtras.encodeNotes(notes)))
    }

    @Test
    fun recordingOffsetRoundTripsAndLegacyDefaults() {
        val mark = Mark(
            "m9", "01024681357", 1000L, 95, 2000L, "", "/x/call_1500.wav", 42
        )
        assertEquals(
            listOf(mark),
            CallExtras.decodeMarks(CallExtras.encodeMarks(listOf(mark)))
        )
        val note = TimedNote(
            "n9", "01024681357", 1000L, 95, 2000L, "hi", "SIM 1", 95, 42
        )
        assertEquals(
            listOf(note),
            CallExtras.decodeNotes(CallExtras.encodeNotes(listOf(note)))
        )
        // Pre-1.9 JSON without the field reads as "not in the recording".
        val legacy = CallExtras.decodeMarks(
            "[{\"id\":\"m1\",\"number\":\"010\",\"offsetSec\":5}]"
        )
        assertEquals(-1L, legacy[0].recordingOffsetSec)
    }

    @Test
    fun recordingStartAndOffsetFromPath() {
        assertEquals(
            1_700_000_000_000L,
            CallExtras.recordingStartFromPath(
                "/data/files/recordings/call_1700000000000.wav"
            )
        )
        assertEquals(0L, CallExtras.recordingStartFromPath("/x/other.wav"))
        assertEquals(0L, CallExtras.recordingStartFromPath(""))
        // Mark 42s after recording start; before start / unknown -> -1.
        assertEquals(42L, CallExtras.recordingOffsetFor(142_000L, 100_000L))
        assertEquals(-1L, CallExtras.recordingOffsetFor(99_000L, 100_000L))
        assertEquals(-1L, CallExtras.recordingOffsetFor(142_000L, 0L))
    }

    @Test
    fun corruptJsonReadsAsEmpty() {
        assertTrue(CallExtras.decodeMarks(null).isEmpty())
        assertTrue(CallExtras.decodeMarks("").isEmpty())
        assertTrue(CallExtras.decodeMarks("not json").isEmpty())
        assertTrue(CallExtras.decodeNotes("[{\"id\":").isEmpty())
        assertEquals("[]", CallExtras.encodeMarks(emptyList()))
    }

    @Test
    fun numberAndSessionMatching() {
        assertTrue(CallExtras.sameNumber("01024681357", "+201024681357"))
        assertTrue(CallExtras.sameNumber("01024681357", "0102 468 1357"))
        assertFalse(CallExtras.sameNumber("01024681357", "01224681357"))
        assertFalse(CallExtras.sameNumber("19777", "01019777000"))
        assertFalse(CallExtras.sameNumber("", "01024681357"))

        val start = 1_700_000_000_000L
        assertTrue(CallExtras.sameSession(start, start))
        assertTrue(CallExtras.sameSession(start, start + 4 * 60_000L))
        assertFalse(CallExtras.sameSession(start, start + 6 * 60_000L))
    }
}

class PostCallShouldShowTest {

    private fun info(
        durationSec: Long,
        dropped: Boolean = false,
        wasIncoming: Boolean = false
    ) = PostCall.Info(
        number = "01024681357",
        durationSec = durationSec,
        dropped = dropped,
        wasIncoming = wasIncoming
    )

    @Test
    fun barOffNeverShows() {
        assertFalse(
            PostCall.shouldShow(info(120), barEnabled = false, skipShort = true)
        )
    }

    @Test
    fun droppedCallShowsForReconnectEvenWhenBarOff() {
        assertTrue(
            PostCall.shouldShow(
                info(120, dropped = true), barEnabled = false,
                skipShort = true, reconnectPrompt = true
            )
        )
        assertFalse(
            PostCall.shouldShow(
                info(120), barEnabled = false,
                skipShort = true, reconnectPrompt = true
            )
        )
    }

    @Test
    fun onlyExplicitErrorCausesCountAsDropped() {
        // DisconnectCause: UNKNOWN=0 ERROR=1 LOCAL=2 REMOTE=3 OTHER=9
        // CONNECTION_MANAGER_NOT_SUPPORTED=10.
        assertTrue(PostCall.isDropped(true, false, 1))
        assertTrue(PostCall.isDropped(true, false, 9))
        assertTrue(PostCall.isDropped(true, false, 10))
        assertFalse(PostCall.isDropped(true, false, 0))
        assertFalse(PostCall.isDropped(true, false, 3))
        assertFalse(PostCall.isDropped(true, true, 1))
        assertFalse(PostCall.isDropped(false, false, 1))
    }

    @Test
    fun shortCallsSkippedExceptDroppedAndMissed() {
        assertFalse(
            PostCall.shouldShow(info(2), barEnabled = true, skipShort = true)
        )
        assertTrue(
            PostCall.shouldShow(
                info(2, dropped = true), barEnabled = true, skipShort = true
            )
        )
        assertTrue(
            PostCall.shouldShow(
                info(0, wasIncoming = true), barEnabled = true, skipShort = true
            )
        )
        assertTrue(
            PostCall.shouldShow(info(2), barEnabled = true, skipShort = false)
        )
        assertTrue(
            PostCall.shouldShow(info(65), barEnabled = true, skipShort = true)
        )
    }
}
