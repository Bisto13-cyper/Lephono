package com.lephono.bisto

import com.lephono.bisto.core.BubbleSystemPreference
import com.lephono.bisto.core.NotificationFallback
import com.lephono.bisto.core.NotificationMode
import com.lephono.bisto.core.NotificationModes
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.UssdDiagnosisMapper
import com.lephono.bisto.core.UssdProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UssdDiagnosisTest {

    @Test
    fun carrierFailureCodesMapToNamedProblems() {
        assertEquals(
            UssdProblem.CARRIER_REJECTED,
            UssdDiagnosisMapper.fromFailureCode(-1).problem
        )
        assertEquals(
            UssdProblem.SERVICE_UNAVAILABLE,
            UssdDiagnosisMapper.fromFailureCode(-2).problem
        )
        val unknown = UssdDiagnosisMapper.fromFailureCode(-99)
        assertEquals(UssdProblem.UNKNOWN, unknown.problem)
        assertEquals(-99, unknown.failureCode)
        // The legacy mapping agrees on the raw codes.
        assertEquals(Phones.UssdFailure.RETURN_FAILURE, Phones.ussdFailure(-1))
        assertEquals(
            Phones.UssdFailure.SERVICE_UNAVAILABLE, Phones.ussdFailure(-2)
        )
    }

    @Test
    fun preflightNamesTheFirstBlocker() {
        fun preflight(
            valid: Boolean = true,
            permission: Boolean = true,
            telephony: Boolean = true,
            simActive: Boolean = true,
            radioOff: Boolean = false
        ) = UssdDiagnosisMapper.preflight(
            valid, permission, telephony, simActive, radioOff
        )?.problem

        assertNull(preflight())
        assertEquals(UssdProblem.INVALID_INPUT, preflight(valid = false))
        assertEquals(UssdProblem.NO_TELEPHONY, preflight(telephony = false))
        assertEquals(
            UssdProblem.PERMISSION_MISSING, preflight(permission = false)
        )
        assertEquals(UssdProblem.SIM_INACTIVE, preflight(simActive = false))
        assertEquals(UssdProblem.NO_SERVICE, preflight(radioOff = true))
        // Priority: invalid beats everything; no-telephony beats permission.
        assertEquals(
            UssdProblem.INVALID_INPUT,
            preflight(valid = false, permission = false, telephony = false)
        )
        assertEquals(
            UssdProblem.NO_TELEPHONY,
            preflight(permission = false, telephony = false)
        )
    }

    @Test
    fun recoveriesOnlyOfferedWhenTheyCanHelp() {
        // Invalid input must never reach Telecom (it would voice-dial digits).
        assertFalse(
            UssdDiagnosisMapper.of(UssdProblem.INVALID_INPUT)
                .canOpenSystemDialer
        )
        assertFalse(
            UssdDiagnosisMapper.of(UssdProblem.NO_TELEPHONY)
                .canOpenSystemDialer
        )
        assertTrue(
            UssdDiagnosisMapper.of(UssdProblem.PLATFORM_RESTRICTED)
                .canOpenSystemDialer
        )
        assertTrue(
            UssdDiagnosisMapper.of(UssdProblem.PERMISSION_MISSING)
                .canOpenSystemDialer
        )
        // Other-SIM retry only for carrier/line problems.
        assertTrue(
            UssdDiagnosisMapper.of(UssdProblem.CARRIER_REJECTED)
                .canRetryOtherSim
        )
        assertTrue(
            UssdDiagnosisMapper.of(UssdProblem.SIM_INACTIVE).canRetryOtherSim
        )
        assertFalse(
            UssdDiagnosisMapper.of(UssdProblem.INVALID_INPUT).canRetryOtherSim
        )
        assertFalse(
            UssdDiagnosisMapper.of(UssdProblem.PERMISSION_MISSING)
                .canRetryOtherSim
        )
    }
}

class NotificationModeTest {

    private fun resolve(
        chosen: NotificationMode,
        sdk: Int = 35,
        enabled: Boolean = true,
        bubblesSystem: Boolean = true,
        popupImportance: Int = NotificationModes.IMPORTANCE_HIGH
    ) = NotificationModes.resolve(
        chosen, sdk, enabled, bubblesSystem, popupImportance
    )

    @Test
    fun chosenModeHonouredWhenSupported() {
        assertEquals(
            NotificationMode.POPUP, resolve(NotificationMode.POPUP).effective
        )
        assertEquals(
            NotificationMode.BUBBLES,
            resolve(NotificationMode.BUBBLES).effective
        )
        assertEquals(
            NotificationMode.STANDARD,
            resolve(NotificationMode.STANDARD).effective
        )
        assertFalse(resolve(NotificationMode.BUBBLES).fellBack)
    }

    @Test
    fun bubblesFallBackWithReason() {
        val old = resolve(NotificationMode.BUBBLES, sdk = 29)
        assertEquals(NotificationMode.STANDARD, old.effective)
        assertEquals(
            NotificationFallback.BUBBLES_UNSUPPORTED_API, old.fallback
        )
        val vetoed = resolve(NotificationMode.BUBBLES, bubblesSystem = false)
        assertEquals(NotificationMode.STANDARD, vetoed.effective)
        assertEquals(
            NotificationFallback.BUBBLES_DISABLED_SYSTEM, vetoed.fallback
        )
    }

    @Test
    fun popupNeedsHighImportanceChannel() {
        val quiet = resolve(NotificationMode.POPUP, popupImportance = 3)
        assertEquals(NotificationMode.STANDARD, quiet.effective)
        assertEquals(NotificationFallback.POPUP_CHANNEL_QUIET, quiet.fallback)
        assertEquals(
            NotificationMode.POPUP,
            resolve(NotificationMode.POPUP, popupImportance = 5).effective
        )
    }

    @Test
    fun notificationsOffOverridesEveryMode() {
        for (mode in NotificationMode.entries) {
            val r = resolve(mode, enabled = false)
            assertEquals(NotificationMode.STANDARD, r.effective)
            assertEquals(
                NotificationFallback.NOTIFICATIONS_DISABLED, r.fallback
            )
        }
    }

    @Test
    fun bubblesAllowedOnlyWhenAndroidActuallyAllows() {
        fun allowed(
            sdk: Int = 35,
            pref: BubbleSystemPreference = BubbleSystemPreference.ALL,
            canBubble: Boolean = true,
            allowOff: Boolean = false,
            importance: Int = NotificationModes.IMPORTANCE_HIGH
        ) = NotificationModes.bubblesAllowedBySystem(
            sdk, pref, canBubble, allowOff, importance
        )
        assertTrue(allowed())
        assertTrue(
            allowed(pref = BubbleSystemPreference.SELECTED, canBubble = true)
        )
        // Rejected states must never read as enabled (item 18).
        assertFalse(allowed(sdk = 29))
        assertFalse(allowed(pref = BubbleSystemPreference.NONE))
        assertFalse(allowed(pref = BubbleSystemPreference.UNKNOWN))
        assertFalse(
            allowed(pref = BubbleSystemPreference.SELECTED, canBubble = false)
        )
        assertFalse(allowed(allowOff = true))
        assertFalse(allowed(importance = 0))
    }

    @Test
    fun legacyToggleMapsToMode() {
        assertEquals(
            NotificationMode.BUBBLES, NotificationMode.legacyDefault(true)
        )
        assertEquals(
            NotificationMode.STANDARD, NotificationMode.legacyDefault(false)
        )
        assertEquals(
            NotificationMode.POPUP, NotificationMode.fromName("popup")
        )
        assertNull(NotificationMode.fromName("nonsense"))
        assertNull(NotificationMode.fromName(null))
    }
}
