package com.lephono.bisto

import com.lephono.bisto.core.CallDurationGuard
import com.lephono.bisto.core.CallForwarding
import com.lephono.bisto.core.CallRow
import com.lephono.bisto.core.CallerReputation
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.RingtoneChoice
import com.lephono.bisto.core.VibrationChoice
import com.lephono.bisto.core.VibrationPattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.9.28 items 7/8/9/11/47 pure logic. */
class CallForwardingTest {

    @Test
    fun codesForEveryKindAndAction() {
        assertEquals(
            "**21*01012345678#",
            CallForwarding.code(
                CallForwarding.Kind.UNCONDITIONAL,
                CallForwarding.Action.REGISTER_AND_ACTIVATE,
                "01012345678"
            )
        )
        assertEquals(
            "**67*+201012345678#",
            CallForwarding.code(
                CallForwarding.Kind.BUSY,
                CallForwarding.Action.REGISTER_AND_ACTIVATE,
                "+20 101 234 5678"
            )
        )
        assertEquals(
            "*61#",
            CallForwarding.code(
                CallForwarding.Kind.NO_REPLY,
                CallForwarding.Action.ACTIVATE
            )
        )
        assertEquals(
            "#62#",
            CallForwarding.code(
                CallForwarding.Kind.UNREACHABLE,
                CallForwarding.Action.DEACTIVATE
            )
        )
        assertEquals(
            "##21#",
            CallForwarding.code(
                CallForwarding.Kind.UNCONDITIONAL,
                CallForwarding.Action.ERASE
            )
        )
        assertEquals(
            "*#67#",
            CallForwarding.code(
                CallForwarding.Kind.BUSY,
                CallForwarding.Action.QUERY
            )
        )
    }

    @Test
    fun noReplyDelayOnlyWhereValid() {
        assertEquals(
            "**61*01012345678*20#",
            CallForwarding.code(
                CallForwarding.Kind.NO_REPLY,
                CallForwarding.Action.REGISTER_AND_ACTIVATE,
                "01012345678",
                delaySeconds = 20
            )
        )
        // Delay on another kind, or a delay the network rejects: no code.
        assertNull(
            CallForwarding.code(
                CallForwarding.Kind.BUSY,
                CallForwarding.Action.REGISTER_AND_ACTIVATE,
                "01012345678",
                delaySeconds = 20
            )
        )
        assertNull(
            CallForwarding.code(
                CallForwarding.Kind.NO_REPLY,
                CallForwarding.Action.REGISTER_AND_ACTIVATE,
                "01012345678",
                delaySeconds = 7
            )
        )
    }

    @Test
    fun invalidTargetsNeverFormACode() {
        for (bad in listOf("", "12", "abc", "010*123", "010#123",
            "+20+1012345678", "1234567890123456")) {
            assertNull(CallForwarding.normalizeTarget(bad))
            assertNull(
                CallForwarding.code(
                    CallForwarding.Kind.UNCONDITIONAL,
                    CallForwarding.Action.REGISTER_AND_ACTIVATE,
                    bad
                )
            )
        }
        // Register without a target is not a code either.
        assertNull(
            CallForwarding.code(
                CallForwarding.Kind.UNCONDITIONAL,
                CallForwarding.Action.REGISTER_AND_ACTIVATE
            )
        )
    }

    @Test
    fun arabicDigitsAndSeparatorsNormalise() {
        assertEquals(
            "01012345678",
            CallForwarding.normalizeTarget("٠١٠-١٢٣٤ ٥٦٧٨")
        )
    }

    @Test
    fun everyBuiltCodeIsAMmiCodeNotAVoiceCall() {
        for (kind in CallForwarding.Kind.entries) {
            for (action in CallForwarding.Action.entries) {
                val code = CallForwarding.code(kind, action, "01012345678")
                assertTrue("$kind/$action -> $code", code != null)
                assertEquals(code, Phones.ussdCode(code!!))
            }
        }
    }

    @Test
    fun responseParsingIsConservative() {
        val active = CallForwarding.parseResponse(
            "Call forwarding active. Calls forwarded to +201012345678"
        )
        assertEquals(CallForwarding.NetworkState.ACTIVE, active.state)
        assertEquals("+201012345678", active.forwardedTo)

        val inactive = CallForwarding.parseResponse(
            "Voice call forwarding not forwarded"
        )
        assertEquals(CallForwarding.NetworkState.INACTIVE, inactive.state)
        assertNull(inactive.forwardedTo)

        // Unrecognised / blank / system chatter: UNKNOWN, never invented.
        for (text in listOf("", "MMI code started", "Request processed",
            "تم بنجاح")) {
            assertEquals(
                text,
                CallForwarding.NetworkState.UNKNOWN,
                CallForwarding.parseResponse(text).state
            )
        }
        assertEquals(
            CallForwarding.NetworkState.INACTIVE,
            CallForwarding.parseResponse("التحويل غير مفعل").state
        )
        assertEquals(
            CallForwarding.NetworkState.ACTIVE,
            CallForwarding.parseResponse("Weiterleitung aktiv").state
        )
    }
}

class CallerReputationTest {

    private val now = 1_800_000_000_000L
    private val day = 24L * 60 * 60 * 1000

    private fun event(type: Int, daysAgo: Long, duration: Long = 0) =
        CallerReputation.Event(type, now - daysAgo * day, duration)

    @Test
    fun contactAndBlockedShortCircuit() {
        val contact = CallerReputation.assessEvents(
            listOf(event(CallerReputation.TYPE_MISSED, 1)),
            blocked = false, isContact = true, nowMillis = now
        )
        assertEquals(CallerReputation.Label.CONTACT, contact.label)
        val blocked = CallerReputation.assessEvents(
            emptyList(), blocked = true, isContact = false, nowMillis = now
        )
        assertEquals(CallerReputation.Label.BLOCKED, blocked.label)
        assertEquals(0, blocked.score)
        assertTrue(blocked.noteworthy)
    }

    @Test
    fun noHistoryIsUnknownNotSuspicious() {
        val result = CallerReputation.assessEvents(
            emptyList(), blocked = false, isContact = false, nowMillis = now
        )
        assertEquals(CallerReputation.Label.UNKNOWN, result.label)
        assertFalse(result.noteworthy)
    }

    @Test
    fun twoWayHistoryIsFamiliarOrRegular() {
        val events = (1..4).map {
            event(CallerReputation.TYPE_OUTGOING, it.toLong(), 120)
        } + (1..3).map {
            event(CallerReputation.TYPE_INCOMING, it.toLong(), 180)
        }
        val result = CallerReputation.assessEvents(
            events, blocked = false, isContact = false, nowMillis = now
        )
        assertTrue(result.score >= 85)
        assertEquals(CallerReputation.Label.REGULAR, result.label)
        assertTrue(
            result.reasons.any {
                it.first == CallerReputation.Reason.YOU_CALLED_THEM
            }
        )
    }

    @Test
    fun repeatedMissedAndRejectedIsNuisance() {
        val events = (1..6).map {
            event(CallerReputation.TYPE_MISSED, it.toLong())
        } + (1..3).map {
            event(CallerReputation.TYPE_REJECTED, it.toLong())
        }
        val result = CallerReputation.assessEvents(
            events, blocked = false, isContact = false, nowMillis = now
        )
        assertEquals(CallerReputation.Label.LIKELY_NUISANCE, result.label)
        assertTrue(result.noteworthy)
    }

    @Test
    fun burstInOneDayCountsAgainst() {
        val burst = (0..5).map {
            CallerReputation.Event(
                CallerReputation.TYPE_MISSED, now - it * 3_600_000L, 0
            )
        }
        assertEquals(6, CallerReputation.maxInWindow(burst, day))
        val result = CallerReputation.assessEvents(
            burst, blocked = false, isContact = false, nowMillis = now
        )
        assertTrue(
            result.reasons.any {
                it.first == CallerReputation.Reason.CALL_BURST
            }
        )
        assertTrue(result.score < 45)
    }

    @Test
    fun sameNumberMatchesNationalAndInternational() {
        assertTrue(
            CallerReputation.sameNumber("01012345678", "+201012345678")
        )
        assertFalse(
            CallerReputation.sameNumber("01012345678", "01098765432")
        )
        assertFalse(CallerReputation.sameNumber("", "01012345678"))
        // Short numbers only match exactly.
        assertTrue(CallerReputation.sameNumber("12345", "12345"))
        assertFalse(CallerReputation.sameNumber("12345", "012345"))
    }

    @Test
    fun assessFiltersRowsToTheNumber() {
        fun row(number: String, type: Int) = CallRow(
            id = 1, number = number, name = null, date = now - day,
            duration = 60, type = type, isNew = false,
            normalized = Phones.normalize(number)
        )
        val rows = listOf(
            row("+201012345678", CallerReputation.TYPE_INCOMING),
            row("01098765432", CallerReputation.TYPE_MISSED)
        )
        val result = CallerReputation.assess(
            "01012345678", rows, blocked = false, isContact = false,
            nowMillis = now
        )
        assertEquals(1, result.totalCalls)
    }
}

class RingtoneVibrationChoiceTest {

    @Test
    fun ringtonePrecedenceContactGroupSimDefault() {
        val groups = listOf("my:1" to "content://group", "sys:2" to "content://g2")
        assertEquals(
            RingtoneChoice.Source.CONTACT,
            RingtoneChoice.resolve("content://contact", groups, "content://sim")
                .source
        )
        val group = RingtoneChoice.resolve(null, groups, "content://sim")
        assertEquals(RingtoneChoice.Source.GROUP, group.source)
        assertEquals("my:1", group.groupKey)
        assertEquals(
            RingtoneChoice.Source.SIM,
            RingtoneChoice.resolve("", emptyList(), "content://sim").source
        )
        val fallback = RingtoneChoice.resolve(null, emptyList(), null)
        assertEquals(RingtoneChoice.Source.DEFAULT, fallback.source)
        assertNull(fallback.uri)
        // Blank group URI falls through to the SIM.
        assertEquals(
            RingtoneChoice.Source.SIM,
            RingtoneChoice.resolve(
                null, listOf("my:1" to " "), "content://sim"
            ).source
        )
    }

    @Test
    fun vibrationPrecedenceAndExplicitNone() {
        val groups = listOf("my:1" to VibrationPattern.HEARTBEAT)
        assertEquals(
            VibrationPattern.SOS,
            VibrationChoice.resolve(
                VibrationPattern.SOS, groups, VibrationPattern.RISING
            ).pattern
        )
        // Explicit NONE at contact level stops the fall-through.
        val none = VibrationChoice.resolve(
            VibrationPattern.NONE, groups, VibrationPattern.RISING
        )
        assertEquals(VibrationPattern.NONE, none.pattern)
        assertEquals(VibrationChoice.Source.CONTACT, none.source)
        assertEquals(
            VibrationPattern.HEARTBEAT,
            VibrationChoice.resolve(null, groups, VibrationPattern.RISING)
                .pattern
        )
        assertEquals(
            VibrationPattern.RISING,
            VibrationChoice.resolve(null, emptyList(), VibrationPattern.RISING)
                .pattern
        )
        assertNull(
            VibrationChoice.resolve(null, emptyList(), null).pattern
        )
    }

    @Test
    fun silentModeIsRespected() {
        assertFalse(VibrationChoice.mayRing(VibrationChoice.RINGER_SILENT))
        assertFalse(VibrationChoice.mayVibrate(VibrationChoice.RINGER_SILENT))
        assertFalse(VibrationChoice.mayRing(VibrationChoice.RINGER_VIBRATE))
        assertTrue(VibrationChoice.mayVibrate(VibrationChoice.RINGER_VIBRATE))
        assertTrue(VibrationChoice.mayRing(VibrationChoice.RINGER_NORMAL))
        assertTrue(VibrationChoice.mayVibrate(VibrationChoice.RINGER_NORMAL))
    }

    @Test
    fun patternsAreDistinctAndNamed() {
        val patterns = VibrationPattern.entries
            .filter { it != VibrationPattern.NONE }
        assertTrue(patterns.size >= 5)
        val shapes = patterns.map { it.timings.toList() }.toSet()
        assertEquals(patterns.size, shapes.size)
        assertEquals(
            VibrationPattern.SOS,
            VibrationPattern.fromName("SOS")
        )
        assertNull(VibrationPattern.fromName("NOPE"))
        assertNull(VibrationPattern.fromName(null))
    }
}

class CallDurationGuardTest {

    private val config = CallDurationGuard.Config(
        enabled = true, thresholdMinutes = 30
    )

    @Test
    fun disabledOrUnconnectedNeverArms() {
        assertNull(
            CallDurationGuard.delayUntilAlert(
                config.copy(enabled = false), 1_000L, 2_000L
            )
        )
        assertNull(
            CallDurationGuard.delayUntilAlert(config, 0L, 2_000L)
        )
    }

    @Test
    fun delayIsThresholdMinusElapsed() {
        val connect = 1_000_000L
        val tenMinutesIn = connect + 10 * 60_000L
        assertEquals(
            20 * 60_000L,
            CallDurationGuard.delayUntilAlert(config, connect, tenMinutesIn)
        )
    }

    @Test
    fun justPassedAlertsNowLongPassedStaysQuiet() {
        val connect = 1_000_000L
        val justPassed = connect + 30 * 60_000L + 5_000L
        assertEquals(
            0L,
            CallDurationGuard.delayUntilAlert(config, connect, justPassed)
        )
        val longPassed = connect + 45 * 60_000L
        assertNull(
            CallDurationGuard.delayUntilAlert(config, connect, longPassed)
        )
    }

    @Test
    fun thresholdClampsAndReached() {
        assertEquals(1, CallDurationGuard.clampThreshold(0))
        assertEquals(600, CallDurationGuard.clampThreshold(10_000))
        assertTrue(CallDurationGuard.reached(config, 30 * 60_000L))
        assertFalse(CallDurationGuard.reached(config, 29 * 60_000L))
        assertFalse(
            CallDurationGuard.reached(
                config.copy(enabled = false), 60 * 60_000L
            )
        )
    }
}
