package com.lephono.bisto

import com.lephono.bisto.core.EndButtonShape
import com.lephono.bisto.core.NotificationNav
import com.lephono.bisto.core.SmsRoleState
import com.lephono.bisto.core.UssdProblem
import com.lephono.bisto.core.UssdDiagnosisMapper
import com.lephono.bisto.core.UssdRouting
import com.lephono.bisto.core.UssdSimSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.9.26 Batch 1 (items 1.1, 1.4, 1.5, 1.6): pure logic for
 * notification/bubble navigation targets, Default-Messages state,
 * USSD Auto-SIM choice, and the square End button shape.
 */
class Batch1926Test {

    // ---- 1.1 notification / bubble target parsing -------------------

    @Test
    fun notificationTargetCarriesThreadAndMessage() {
        val target = NotificationNav.parse(
            tabKey = "messages", threadId = 42L, threadTitle = "Mama",
            threadAddress = "+201012345678", messageId = 9001L,
            token = "sms:42:9001:123"
        )!!
        assertTrue(target.isThread)
        assertEquals(42L, target.threadId)
        assertEquals(9001L, target.messageId)
        assertEquals("messages", target.tabKey)
    }

    @Test
    fun addressOnlyTapIsStillAThreadNotMessagesHome() {
        // Provider insert refused: thread id unknown, address known.
        val target = NotificationNav.parse(
            tabKey = "messages", threadId = -1L, threadTitle = "",
            threadAddress = "01012345678", messageId = -1L, token = "t"
        )!!
        assertTrue(target.isThread)
        assertEquals(-1L, target.threadId)
        assertEquals("01012345678", target.threadAddress)
        assertEquals("01012345678", target.threadTitle)
    }

    @Test
    fun tabOnlyAndEmptyTargets() {
        val tab = NotificationNav.parse("phone", -1L, null, null, -1L, null)!!
        assertFalse(tab.isThread)
        assertEquals("phone", tab.tabKey)
        assertNull(NotificationNav.parse(null, -1L, "", "", -1L, ""))
        assertNull(NotificationNav.parse("  ", 0L, null, " ", 0L, null))
    }

    @Test
    fun notificationTokenStablePerPost() {
        assertEquals(
            NotificationNav.tokenFor(42L, "+2010", 7L, 100L),
            NotificationNav.tokenFor(42L, "+2099", 7L, 100L)
        )
        assertTrue(
            NotificationNav.tokenFor(42L, "+2010", 7L, 100L) !=
                NotificationNav.tokenFor(42L, "+2010", 8L, 100L)
        )
    }

    @Test
    fun duplicateTokenNeverRenavigates() {
        val target = NotificationNav.parse(
            "messages", 42L, "Mama", "+201012345678", 9001L, "tok"
        )!!
        // Recreation replaying the retained intent / repeated tap.
        assertEquals(
            NotificationNav.Decision.DUPLICATE,
            NotificationNav.decide(target, "tok", -1L, "", -1L)
        )
        // A new message (new token) in the same thread navigates.
        val newer = target.copy(messageId = 9002L, token = "tok2")
        assertEquals(
            NotificationNav.Decision.NAVIGATE,
            NotificationNav.decide(newer, "tok", 42L, "+201012345678", 9001L)
        )
    }

    @Test
    fun alreadyViewingSameMessageIsNoOp() {
        val target = NotificationNav.parse(
            "messages", 42L, "Mama", "+201012345678", 9001L, "tok"
        )!!
        assertEquals(
            NotificationNav.Decision.ALREADY_THERE,
            NotificationNav.decide(target, "", 42L, "+201012345678", 9001L)
        )
        // Address-only target matching the open thread by number tail.
        val byAddress = target.copy(threadId = -1L, threadAddress = "01012345678")
        assertEquals(
            NotificationNav.Decision.ALREADY_THERE,
            NotificationNav.decide(byAddress, "", 42L, "+201012345678", 9001L)
        )
        // Different conversation navigates.
        assertEquals(
            NotificationNav.Decision.NAVIGATE,
            NotificationNav.decide(target, "", 43L, "+201099999999", -1L)
        )
    }

    // ---- 1.4 Default Messages state ---------------------------------

    @Test
    fun smsRoleHeldByRoleManagerEvenIfLegacyPackageLags() {
        val d = SmsRoleState.decide(
            roleHeld = true, defaultSmsPackage = "com.other.sms",
            ownPackage = "com.lephono.bisto", roleAvailable = true
        )
        assertTrue(d.held)
        assertFalse(d.showRequest)
    }

    @Test
    fun smsRoleHeldByDefaultPackageEvenIfRoleLags() {
        val d = SmsRoleState.decide(
            roleHeld = false, defaultSmsPackage = "com.lephono.bisto",
            ownPackage = "com.lephono.bisto", roleAvailable = true
        )
        assertTrue(d.held)
        assertFalse(d.showRequest)
    }

    @Test
    fun smsRequestOnlyWhenGenuinelyNotHeld() {
        assertTrue(
            SmsRoleState.decide(false, "com.other.sms", "com.lephono.bisto", true)
                .showRequest
        )
        // RoleManager unavailable: fall back to the package value.
        assertTrue(
            SmsRoleState.decide(null, null, "com.lephono.bisto", true).showRequest
        )
        assertFalse(
            SmsRoleState.decide(null, "com.lephono.bisto", "com.lephono.bisto", true)
                .showRequest
        )
        // No SMS role on this device: no request to show.
        val unavailable =
            SmsRoleState.decide(false, "com.other.sms", "com.lephono.bisto", false)
        assertFalse(unavailable.held)
        assertFalse(unavailable.showRequest)
    }

    // ---- 1.5 USSD Auto SIM -------------------------------------------

    @Test
    fun ussdManualSimPreserved() {
        val d = UssdSimSelection.resolve(
            explicitSubId = 12, appDefaultSubId = 11,
            systemDefaultSubId = 11, available = listOf(11, 12)
        )
        assertEquals(12, d.subId)
        assertEquals(UssdSimSelection.Source.EXPLICIT, d.source)
        // Even when the active list cannot confirm it: never switch
        // carrier silently; the platform fails honestly instead.
        assertEquals(
            12,
            UssdSimSelection.resolve(12, -1, -1, emptyList()).subId
        )
    }

    @Test
    fun ussdAutoUsesAppThenSystemDefault() {
        assertEquals(
            11,
            UssdSimSelection.resolve(null, 11, 12, listOf(11, 12)).subId
        )
        val system = UssdSimSelection.resolve(null, -1, 12, listOf(11, 12))
        assertEquals(12, system.subId)
        assertEquals(UssdSimSelection.Source.SYSTEM_DEFAULT, system.source)
        // Stale app default (SIM removed) falls through to system.
        assertEquals(
            12,
            UssdSimSelection.resolve(null, 99, 12, listOf(11, 12)).subId
        )
    }

    @Test
    fun ussdAutoAsksWhenNoReliableChoice() {
        val d = UssdSimSelection.resolve(null, -1, -1, listOf(11, 12))
        assertTrue(d.ask)
        assertNull(d.subId)
        // Single line: nothing to ask.
        val single = UssdSimSelection.resolve(null, -1, -1, listOf(11))
        assertEquals(11, single.subId)
        assertFalse(single.ask)
        // Unreadable line list: known system default still wins,
        // otherwise unknown (unbound manager, diagnosed elsewhere).
        assertEquals(
            12,
            UssdSimSelection.resolve(null, -1, 12, emptyList()).subId
        )
        assertEquals(
            UssdSimSelection.Source.UNKNOWN,
            UssdSimSelection.resolve(null, -1, -1, emptyList()).source
        )
    }

    @Test
    fun plainUssdNeverAutoFallsBackToTelecomCall() {
        for (code in listOf(-1, -2, -3, 0, 100)) {
            assertNull(UssdRouting.autoFallback(code))
        }
        // True MMI still routes to Telecom; plain USSD to the request.
        assertEquals(
            com.lephono.bisto.core.UssdRoute.SEND_REQUEST,
            UssdRouting.routeFor("*100#")
        )
        assertEquals(
            com.lephono.bisto.core.UssdRoute.TELECOM_MMI,
            UssdRouting.routeFor("*#21#")
        )
        assertFalse(
            UssdDiagnosisMapper.of(UssdProblem.SIM_CHOICE_REQUIRED)
                .canOpenSystemDialer
        )
    }

    // ---- 1.6 square End button ---------------------------------------

    @Test
    fun squareEndButtonGeometry() {
        val square = EndButtonShape.geometryFor("SQUARE")
        assertEquals(1f, square.widthFactor, 0.001f)
        assertTrue(square.cornerPercent in 1..49)
        assertFalse(square.labelBesideIcon)
        assertTrue(EndButtonShape.isSquare("SQUARE"))
        assertFalse(EndButtonShape.isSquare("CIRCLE"))
    }

    @Test
    fun existingEndShapesUnchanged() {
        val circle = EndButtonShape.geometryFor("CIRCLE")
        assertEquals(1f, circle.widthFactor, 0.001f)
        assertEquals(50, circle.cornerPercent)
        assertFalse(circle.labelBesideIcon)
        val pill = EndButtonShape.geometryFor("PILL")
        assertEquals(2.3f, pill.widthFactor, 0.001f)
        assertEquals(50, pill.cornerPercent)
        assertTrue(pill.labelBesideIcon)
        // Unknown/legacy names fall back to the circle, like prefs.
        assertEquals(circle, EndButtonShape.geometryFor("ROUND"))
        assertEquals(circle, EndButtonShape.geometryFor(null))
    }
}
