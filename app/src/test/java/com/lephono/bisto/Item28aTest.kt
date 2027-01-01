package com.lephono.bisto

import com.lephono.bisto.core.FeatureTogglesAudit
import com.lephono.bisto.core.PermissionAudit
import com.lephono.bisto.core.SelfCheckReveal
import com.lephono.bisto.core.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.9.28 items 1 (dead feature toggles), 3 (self-check reveal), 42 (permission audit). */
class Item28aTest {

    // ---- Item 1: every toggle has a verdict, none left dead -------------------

    @Test
    fun auditCoversEveryFeatureToggle() {
        assertEquals(
            Settings.FEATURE_KEYS.toSet(),
            FeatureTogglesAudit.AUDITS.map { it.key }.toSet()
        )
    }

    @Test
    fun screeningNeedsToggleAndItsOwnSwitch() {
        assertTrue(FeatureTogglesAudit.screeningActive(true, true))
        assertFalse(FeatureTogglesAudit.screeningActive(false, true))
        assertFalse(FeatureTogglesAudit.screeningActive(true, false))
        assertFalse(FeatureTogglesAudit.screeningActive(false, false))
    }

    @Test
    fun codesVaultAndSmartSearchFollowTheirToggles() {
        assertTrue(FeatureTogglesAudit.codesVaultOpen(true))
        assertFalse(FeatureTogglesAudit.codesVaultOpen(false))
        assertTrue(FeatureTogglesAudit.smartSearchActive(true))
        assertFalse(FeatureTogglesAudit.smartSearchActive(false))
    }

    @Test
    fun groupMessagingOffStillAllowsSingleRecipient() {
        assertTrue(FeatureTogglesAudit.groupMessageAllowed(false, 0))
        assertTrue(FeatureTogglesAudit.groupMessageAllowed(false, 1))
        assertFalse(FeatureTogglesAudit.groupMessageAllowed(false, 2))
        assertTrue(FeatureTogglesAudit.groupMessageAllowed(true, 5))
        assertFalse(FeatureTogglesAudit.groupMessageAllVisible(false, 5))
        assertFalse(FeatureTogglesAudit.groupMessageAllVisible(true, 1))
        assertTrue(FeatureTogglesAudit.groupMessageAllVisible(true, 2))
    }

    // ---- Item 3: three taps reveal, slow taps do not ----------------------------

    @Test
    fun threeQuickTapsReveal() {
        var state = SelfCheckReveal.TapState()
        var result = SelfCheckReveal.onTap(state, 1_000, alreadyRevealed = false)
        assertFalse(result.revealedNow)
        assertEquals(2, result.remaining)
        state = result.state
        result = SelfCheckReveal.onTap(state, 1_500, alreadyRevealed = false)
        assertFalse(result.revealedNow)
        assertEquals(1, result.remaining)
        state = result.state
        result = SelfCheckReveal.onTap(state, 2_000, alreadyRevealed = false)
        assertTrue(result.revealedNow)
        assertEquals(0, result.remaining)
    }

    @Test
    fun slowTapsRestartTheCount() {
        var result = SelfCheckReveal.onTap(
            SelfCheckReveal.TapState(), 1_000, alreadyRevealed = false
        )
        result = SelfCheckReveal.onTap(
            result.state, 1_000 + SelfCheckReveal.TAP_WINDOW_MS + 1,
            alreadyRevealed = false
        )
        assertFalse(result.revealedNow)
        assertEquals(2, result.remaining)
    }

    @Test
    fun tapsWhileRevealedDoNothing() {
        val result = SelfCheckReveal.onTap(
            SelfCheckReveal.TapState(2, 1_000), 1_100, alreadyRevealed = true
        )
        assertFalse(result.revealedNow)
        assertEquals(0, result.remaining)
    }

    // ---- Item 42: honest permission classification ------------------------------

    private fun classify(
        permission: String,
        protection: Int = PermissionAudit.PROTECTION_DANGEROUS,
        granted: Boolean = false,
        sdk: Int = 35,
        smsRole: Boolean = false,
        fullScreen: Boolean = false,
        notifications: Boolean = true
    ) = PermissionAudit.classify(
        permission, protection, granted, sdk, smsRole, fullScreen, notifications
    )

    @Test
    fun runtimePermissionGrantedAndDenied() {
        assertEquals(
            PermissionAudit.Status.GRANTED,
            classify("android.permission.READ_CONTACTS", granted = true)
        )
        assertEquals(
            PermissionAudit.Status.DENIED,
            classify("android.permission.READ_CONTACTS", granted = false)
        )
    }

    @Test
    fun normalPermissionIsAutoGranted() {
        assertEquals(
            PermissionAudit.Status.AUTO_GRANTED,
            classify(
                "android.permission.VIBRATE",
                protection = PermissionAudit.PROTECTION_NORMAL, granted = true
            )
        )
    }

    @Test
    fun mmsPermissionsFollowTheSmsRole() {
        assertEquals(
            PermissionAudit.Status.ROLE_GRANTED,
            classify(
                "android.permission.RECEIVE_WAP_PUSH",
                protection = PermissionAudit.PROTECTION_SIGNATURE,
                granted = false, smsRole = true
            )
        )
        assertEquals(
            PermissionAudit.Status.DENIED,
            classify(
                "android.permission.RECEIVE_MMS",
                granted = false, smsRole = false
            )
        )
    }

    @Test
    fun fullScreenIntentIsSpecialAccessOnAndroid14() {
        assertEquals(
            PermissionAudit.Status.SPECIAL_GRANTED,
            classify(
                "android.permission.USE_FULL_SCREEN_INTENT",
                protection = PermissionAudit.PROTECTION_NORMAL,
                sdk = 34, fullScreen = true
            )
        )
        assertEquals(
            PermissionAudit.Status.SPECIAL_DENIED,
            classify(
                "android.permission.USE_FULL_SCREEN_INTENT",
                protection = PermissionAudit.PROTECTION_NORMAL,
                sdk = 35, fullScreen = false
            )
        )
        assertEquals(
            PermissionAudit.Status.AUTO_GRANTED,
            classify(
                "android.permission.USE_FULL_SCREEN_INTENT",
                protection = PermissionAudit.PROTECTION_NORMAL, sdk = 33
            )
        )
    }

    @Test
    fun newerPermissionsAreNotApplicableOnOlderAndroid() {
        assertEquals(
            PermissionAudit.Status.NOT_APPLICABLE,
            classify("android.permission.BLUETOOTH_CONNECT", sdk = 30)
        )
        assertEquals(
            PermissionAudit.Status.NOT_APPLICABLE,
            classify(
                "android.permission.FOREGROUND_SERVICE_PHONE_CALL",
                protection = PermissionAudit.PROTECTION_NORMAL, sdk = 33
            )
        )
    }

    @Test
    fun postNotificationsBeforeAndroid13UsesTheSystemSwitch() {
        assertEquals(
            PermissionAudit.Status.SPECIAL_GRANTED,
            classify(
                "android.permission.POST_NOTIFICATIONS", sdk = 32,
                notifications = true
            )
        )
        assertEquals(
            PermissionAudit.Status.SPECIAL_DENIED,
            classify(
                "android.permission.POST_NOTIFICATIONS", sdk = 32,
                notifications = false
            )
        )
    }

    @Test
    fun everyManifestPermissionIsExplained() {
        // The 25 permissions declared in AndroidManifest.xml at 1.9.28.
        assertEquals(26, PermissionAudit.EXPLAINED.size)
        assertFalse("android.permission.INTERNET" in PermissionAudit.EXPLAINED)
    }
}
