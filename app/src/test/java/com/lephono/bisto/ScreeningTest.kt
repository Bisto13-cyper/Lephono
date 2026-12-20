package com.lephono.bisto

import com.lephono.bisto.platform.ScreeningAction
import com.lephono.bisto.platform.ScreeningConfig
import com.lephono.bisto.platform.ScreeningPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreeningTest {

    private fun decide(
        config: ScreeningConfig = ScreeningConfig(),
        raw: String? = "+201012345678",
        presentation: Int = ScreeningPrefs.PRESENTATION_ALLOWED,
        blocked: Set<String> = emptySet(),
        isContact: Boolean = false,
        recent: Set<String> = emptySet()
    ) = ScreeningPrefs.decide(config, raw, presentation, blocked, isContact, recent)

    @Test
    fun blocklistedNumberIsRejectedByDefault() {
        val d = decide(blocked = setOf("+201012345678"))
        assertEquals(ScreeningAction.REJECT, d.action)
        assertEquals("blocklist", d.reason)
    }

    @Test
    fun blocklistMatchesNationalFormOfSameNumber() {
        // Stored normalised; caller presented in national form.
        val d = decide(raw = "01012345678", blocked = setOf("+201012345678"))
        assertEquals(ScreeningAction.REJECT, d.action)
    }

    @Test
    fun blocklistBeatsContactAllow() {
        val d = decide(blocked = setOf("+201012345678"), isContact = true)
        assertEquals(ScreeningAction.REJECT, d.action)
    }

    @Test
    fun contactRingsThroughSpamRule() {
        val config = ScreeningConfig(spamPrefixes = setOf("+20"))
        val d = decide(config = config, isContact = true)
        assertEquals(ScreeningAction.ALLOW, d.action)
        assertEquals("contact", d.reason)
    }

    @Test
    fun privateCallerFollowsPrivateRule() {
        val config = ScreeningConfig(privateAction = ScreeningAction.REJECT)
        val d = decide(
            config = config, raw = null,
            presentation = ScreeningPrefs.PRESENTATION_RESTRICTED
        )
        assertEquals(ScreeningAction.REJECT, d.action)
        assertEquals("private", d.reason)
    }

    @Test
    fun missingHandleDoesNotCrashAndUsesUnknownRule() {
        val config = ScreeningConfig(unknownAction = ScreeningAction.SILENCE)
        val d = decide(
            config = config, raw = "",
            presentation = ScreeningPrefs.PRESENTATION_UNAVAILABLE
        )
        assertEquals(ScreeningAction.SILENCE, d.action)
        assertEquals("unknown", d.reason)
    }

    @Test
    fun spamPrefixIsSilencedByDefault() {
        val config = ScreeningConfig(spamPrefixes = setOf("+1900"))
        val d = decide(config = config, raw = "+19005550123")
        assertEquals(ScreeningAction.SILENCE, d.action)
        assertEquals("spam-prefix", d.reason)
    }

    @Test
    fun internationalRuleNeedsAHomeCountryCode() {
        val noHome = ScreeningConfig(internationalAction = ScreeningAction.REJECT)
        assertEquals(
            ScreeningAction.ALLOW,
            decide(config = noHome, raw = "+442071234567").action
        )
        val withHome = ScreeningConfig(
            internationalAction = ScreeningAction.REJECT,
            homeCountryCode = "+20"
        )
        assertEquals(
            ScreeningAction.REJECT,
            decide(config = withHome, raw = "+442071234567").action
        )
        assertEquals(
            ScreeningAction.ALLOW,
            decide(config = withHome, raw = "+201012345678").action
        )
    }

    @Test
    fun repeatCallerBypassesSpamButNotBlocklist() {
        val config = ScreeningConfig(
            spamPrefixes = setOf("+1900"),
            repeatAllowMinutes = 15
        )
        val spam = decide(
            config = config, raw = "+19005550123",
            recent = setOf("+19005550123")
        )
        assertEquals(ScreeningAction.ALLOW, spam.action)
        assertEquals("repeat-caller", spam.reason)

        val blocked = decide(
            config = config, raw = "+19005550123",
            blocked = setOf("+19005550123"),
            recent = setOf("+19005550123")
        )
        assertEquals(ScreeningAction.REJECT, blocked.action)
    }

    @Test
    fun screeningOffAllowsEverything() {
        val config = ScreeningConfig(
            enabled = false,
            privateAction = ScreeningAction.REJECT
        )
        val d = decide(
            config = config, raw = null,
            presentation = ScreeningPrefs.PRESENTATION_RESTRICTED,
            blocked = setOf("+201012345678")
        )
        assertEquals(ScreeningAction.ALLOW, d.action)
    }

    @Test
    fun shortSuffixIsNotABlocklistMatch() {
        assertFalse(ScreeningPrefs.matchesBlocked("+201234567", setOf("+441234567")))
        assertTrue(ScreeningPrefs.matchesBlocked("+201012345678", setOf("+201012345678")))
    }
}
