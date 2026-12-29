package com.lephono.bisto

import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.UssdHistoryCodec
import com.lephono.bisto.core.UssdHistoryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UssdDetectionTest {

    @Test
    fun plainCarrierCodesAreUssd() {
        assertTrue(Phones.isUssd("*100#"))
        assertTrue(Phones.isUssd("*2#"))
        assertTrue(Phones.isUssd("#31#"))
        assertTrue(Phones.isUssd("*123*1#"))
        assertTrue(Phones.isUssd("*123*1*2*3#"))
    }

    @Test
    fun mmiPrefixesAreUssd() {
        assertTrue(Phones.isUssd("**21*01012345678#")) // registration
        assertTrue(Phones.isUssd("*21*01012345678#")) // activation
        assertTrue(Phones.isUssd("#21#")) // deactivation
        assertTrue(Phones.isUssd("##002#")) // erasure
        assertTrue(Phones.isUssd("*#21#")) // interrogation
        assertTrue(Phones.isUssd("*#06#")) // IMEI
        assertTrue(Phones.isUssd("*#*#4636#*#*")) // service code
    }

    @Test
    fun parameterMayCarryAPlusNumber() {
        assertTrue(Phones.isUssd("**21*+201012345678#"))
    }

    @Test
    fun incompleteCodesAreNotUssd() {
        assertFalse(Phones.isUssd("*"))
        assertFalse(Phones.isUssd("#"))
        assertFalse(Phones.isUssd("*#"))
        assertFalse(Phones.isUssd("*100")) // no closing #: must not voice-dial "100"
        assertFalse(Phones.isUssd("#31"))
        assertFalse(Phones.isUssd("**#"))
        assertFalse(Phones.isUssd("*##"))
        assertFalse(Phones.isUssd("*100#extra"))
        assertFalse(Phones.isUssd("*abc#"))
    }

    @Test
    fun plainNumbersAreNotUssd() {
        assertFalse(Phones.isUssd("01012345678"))
        assertFalse(Phones.isUssd("+201012345678"))
        assertFalse(Phones.isUssd("100#"))
        assertFalse(Phones.isUssd(""))
        assertFalse(Phones.isUssd("   "))
    }

    @Test
    fun codeShapedInputIsStillACode() {
        // isCode is the wider net: half-typed codes are codes, just not sendable.
        assertTrue(Phones.isCode("*100"))
        assertTrue(Phones.isCode("#31"))
        assertFalse(Phones.isCode("01012345678"))
    }

    @Test
    fun ussdCodeNormalisesSpacesAndArabicDigits() {
        assertEquals("*100#", Phones.ussdCode(" *100# "))
        assertEquals("*100#", Phones.ussdCode("* 100 #"))
        assertEquals("*100#", Phones.ussdCode("*١٠٠#"))
        assertEquals("*#06#", Phones.ussdCode("*#۰۶#"))
        assertNull(Phones.ussdCode("*100"))
        assertNull(Phones.ussdCode("01012345678"))
    }

    @Test
    fun formatLeavesUssdAlone() {
        assertEquals("*100#", Phones.format("*100#"))
        assertEquals("*#06#", Phones.format("*#06#"))
    }
}

class UssdFailureTest {

    @Test
    fun telephonyFailureCodesMapToKinds() {
        assertEquals(Phones.UssdFailure.RETURN_FAILURE, Phones.ussdFailure(-1))
        assertEquals(Phones.UssdFailure.SERVICE_UNAVAILABLE, Phones.ussdFailure(-2))
        assertEquals(Phones.UssdFailure.UNKNOWN, Phones.ussdFailure(0))
        assertEquals(Phones.UssdFailure.UNKNOWN, Phones.ussdFailure(-99))
    }
}

class SimSelectionTest {

    @Test
    fun tapCyclesAutoSim1Sim2Auto() {
        val lines = listOf(11, 22)
        assertEquals(11, Phones.nextSimSelection(null, lines))
        assertEquals(22, Phones.nextSimSelection(11, lines))
        assertNull(Phones.nextSimSelection(22, lines))
    }

    @Test
    fun cycleCoversEveryLineBeforeReturningToAuto() {
        val lines = listOf(1, 2, 3)
        assertEquals(3, Phones.nextSimSelection(2, lines))
        assertNull(Phones.nextSimSelection(3, lines))
    }

    @Test
    fun staleOrMissingSelectionRestartsAtAuto() {
        assertNull(Phones.nextSimSelection(99, listOf(11, 22)))
        assertNull(Phones.nextSimSelection(null, emptyList()))
        assertNull(Phones.nextSimSelection(11, emptyList()))
    }

    @Test
    fun savedSelectionResolvesOnlyWhileTheLineExists() {
        assertEquals(22, Phones.resolveSimSelection(22, listOf(11, 22)))
        assertNull(Phones.resolveSimSelection(22, listOf(11)))
        assertNull(Phones.resolveSimSelection(null, listOf(11, 22)))
        assertNull(Phones.resolveSimSelection(22, emptyList()))
    }
}


class UssdReplyAndServiceTest {
    @Test
    fun replyNormalisesArabicDigitsAndSpaces() {
        assertEquals("1", Phones.ussdReply(" ١ "))
        assertEquals("*100#", Phones.ussdReply("* ١٠٠ #"))
        assertNull(Phones.ussdReply(""))
        assertNull(Phones.ussdReply("abc"))
    }

    @Test
    fun serviceCodesAreDetectedForHandoff() {
        assertTrue(Phones.isServiceCode("*#*#4636#*#*"))
        assertFalse(Phones.isServiceCode("*100#"))
        assertFalse(Phones.isServiceCode("*#06#"))
    }
}

class UssdHistoryCodecTest {
    @Test
    fun roundTripsAndCaps() {
        val entry = UssdHistoryEntry("*100#", 7, "SIM 1 · Vodafone", 1234L, "Balance\t10\nEGP")
        val decoded = UssdHistoryCodec.decode(UssdHistoryCodec.encode(listOf(entry)))
        assertEquals(1, decoded.size)
        assertEquals("*100#", decoded[0].code)
        assertEquals(7, decoded[0].subId)
        assertEquals("Balance 10 EGP", decoded[0].result)
        val many = (1..80).map { UssdHistoryEntry("*$it#", -1, "Auto", it.toLong(), "ok") }
        assertEquals(
            UssdHistoryCodec.MAX_ENTRIES,
            UssdHistoryCodec.decode(UssdHistoryCodec.encode(many)).size
        )
        assertTrue(UssdHistoryCodec.decode(null).isEmpty())
        assertTrue(UssdHistoryCodec.decode("garbage").isEmpty())
    }
}

class UssdRoutingTest {
    @Test fun plainCarrierUssdUsesSendRequest() {
        org.junit.Assert.assertEquals(com.lephono.bisto.core.UssdRoute.SEND_REQUEST,
            com.lephono.bisto.core.UssdRouting.routeFor("*100#"))
        org.junit.Assert.assertEquals(com.lephono.bisto.core.UssdRoute.SEND_REQUEST,
            com.lephono.bisto.core.UssdRouting.routeFor("*011#"))
        org.junit.Assert.assertEquals(com.lephono.bisto.core.UssdRoute.SEND_REQUEST,
            com.lephono.bisto.core.UssdRouting.routeFor("*123*1*2#"))
    }
    @Test fun supplementaryMmiUsesTelecom() {
        for (c in listOf("*#21#","#21#","##002#","**21*01012345678#","*21*01012345678#","*004*01012345678#","*#06#"))
            org.junit.Assert.assertEquals(c, com.lephono.bisto.core.UssdRoute.TELECOM_MMI,
                com.lephono.bisto.core.UssdRouting.routeFor(c))
    }
    @Test fun serviceCodeUsesSystemDialer() {
        org.junit.Assert.assertEquals(com.lephono.bisto.core.UssdRoute.SYSTEM_DIALER,
            com.lephono.bisto.core.UssdRouting.routeFor("*#*#4636#*#*"))
    }
    @Test fun autoFallbackOnlyForFailureCodes() {
        // 1.9.26 item 1.5: plain USSD never auto-falls-back to a
        // Telecom/system-dialer call; failures are reported and the
        // system-dialer prefill is an explicit owner tap.
        org.junit.Assert.assertNull(com.lephono.bisto.core.UssdRouting.autoFallback(-1))
        org.junit.Assert.assertNull(com.lephono.bisto.core.UssdRouting.autoFallback(-2))
        org.junit.Assert.assertNull(com.lephono.bisto.core.UssdRouting.autoFallback(-3))
        org.junit.Assert.assertNull(com.lephono.bisto.core.UssdRouting.autoFallback(100))
        org.junit.Assert.assertEquals(com.lephono.bisto.core.UssdProblem.PLATFORM_RESTRICTED,
            com.lephono.bisto.core.UssdDiagnosisMapper.fromFailureCode(-3).problem)
    }
}
