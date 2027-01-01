package com.lephono.bisto.core

/**
 * 1.9.28 item 1: audit of the Feature Toggles (Settings > App > Features).
 *
 * Two of the six toggles were already wired before this item:
 *  - call_recording gates the Record button in ui/InCallActivity.kt
 *  - speed_dial gates the speed-dial strip + long-press dialling in
 *    ui/screens/PhoneScreen.kt
 *
 * The other four were dead: the switch persisted (Prefs "feature_toggles",
 * backed up in Backup.kt) but nothing read it. Each is now wired at the
 * feature itself, so turning it off genuinely stops the feature while
 * leaving its stored data untouched (hiding/disabling never deletes):
 *
 *  - screening: platform/LephonoCallScreeningService answers ALLOW for
 *    every call while the toggle is off, whatever the screening rules
 *    (platform/ScreeningPrefs) say. The toggle is the master gate above
 *    the Screening settings screen's own enabled switch; both must be on
 *    for any rule (blocklist included) to act. Kept rather than removed:
 *    it is the one place an owner can silence all screening at once.
 *  - codes_vault: the vault entry points (Phone tab lock button, Recent
 *    card) are hidden and ui/screens/CodesScreen itself refuses to open
 *    while off. Stored codes are not deleted or altered.
 *  - smart_search: the Phone tab falls back to plain T9 contact search;
 *    SmartSearch hits (recents/notes/unknown) and the filter chips are
 *    not computed or shown while off.
 *  - group_messaging: "message a whole contact group at once" is removed
 *    from the group header and the message chooser in Contacts, and
 *    sendGroupMessage refuses multi-recipient sends while off. Messaging
 *    one member at a time keeps working; message groups (the separate
 *    Messages-tab grouping) are a different concept and are untouched.
 *
 * No toggle is recommended for removal: none is always-on by platform
 * rule and none is platform-blocked; each now has a real gate. The pure
 * predicates below are the single definition of each gate so the service,
 * the screens and the tests cannot drift apart.
 */
object FeatureTogglesAudit {

    enum class Verdict {
        /** Already gated its feature before 1.9.28 item 1. */
        ALREADY_WIRED,

        /** Was dead; wired by 1.9.28 item 1 at the feature surface. */
        WIRED_1_9_28
    }

    data class ToggleAudit(
        val key: String,
        val verdict: Verdict,
        /** Where the gate lives, for diagnostics/reporting. Not UI text. */
        val gate: String
    )

    val AUDITS: List<ToggleAudit> = listOf(
        ToggleAudit(
            Settings.FEATURE_CALL_RECORDING, Verdict.ALREADY_WIRED,
            "ui/InCallActivity.kt Record button"
        ),
        ToggleAudit(
            Settings.FEATURE_SCREENING, Verdict.WIRED_1_9_28,
            "platform/LephonoCallScreeningService.screen() master gate"
        ),
        ToggleAudit(
            Settings.FEATURE_SPEED_DIAL, Verdict.ALREADY_WIRED,
            "ui/screens/PhoneScreen.kt strip + long-press digit"
        ),
        ToggleAudit(
            Settings.FEATURE_CODES_VAULT, Verdict.WIRED_1_9_28,
            "ui/screens/CodesScreen.kt + Phone/Recent entry points"
        ),
        ToggleAudit(
            Settings.FEATURE_SMART_SEARCH, Verdict.WIRED_1_9_28,
            "ui/screens/PhoneScreen.kt SmartSearch hits + filter chips"
        ),
        ToggleAudit(
            Settings.FEATURE_GROUP_MESSAGING, Verdict.WIRED_1_9_28,
            "ui/screens/ContactsScreen.kt message-all + sendGroupMessage"
        )
    )

    /** Screening acts only when the feature toggle AND its own switch are on. */
    fun screeningActive(featureOn: Boolean, screeningConfigEnabled: Boolean): Boolean =
        featureOn && screeningConfigEnabled

    /** The codes vault may open only while its toggle is on. */
    fun codesVaultOpen(featureOn: Boolean): Boolean = featureOn

    /** SmartSearch hits/chips exist only while its toggle is on. */
    fun smartSearchActive(featureOn: Boolean): Boolean = featureOn

    /**
     * A send to [recipientCount] people is allowed while the toggle is
     * off only when it is not a group send at all (0 or 1 recipient).
     */
    fun groupMessageAllowed(featureOn: Boolean, recipientCount: Int): Boolean =
        recipientCount <= 1 || featureOn

    /** The "message all" action is offered only for a real group, toggle on. */
    fun groupMessageAllVisible(featureOn: Boolean, recipientCount: Int): Boolean =
        featureOn && recipientCount > 1
}

/**
 * 1.9.28 item 3: developer-mode-style reveal for Self-Check. Tapping the
 * version row [TAPS_TO_REVEAL] times (each tap within [TAP_WINDOW_MS] of
 * the previous one) reveals it; the revealed state itself is persisted by
 * data/SelfCheckPrefs, and a button inside Self-Check hides it again.
 * Pure so the counting is unit-testable without Android.
 */
object SelfCheckReveal {

    const val TAPS_TO_REVEAL = 3
    const val TAP_WINDOW_MS = 3_000L

    data class TapState(val count: Int = 0, val lastTapAtMs: Long = 0L)

    data class TapResult(
        val state: TapState,
        /** True only on the tap that crosses the threshold. */
        val revealedNow: Boolean,
        /** Taps still needed after this one; 0 once revealed. */
        val remaining: Int
    )

    fun onTap(state: TapState, nowMs: Long, alreadyRevealed: Boolean): TapResult {
        if (alreadyRevealed) {
            return TapResult(TapState(), revealedNow = false, remaining = 0)
        }
        val withinWindow = state.count > 0 &&
            nowMs >= state.lastTapAtMs &&
            nowMs - state.lastTapAtMs <= TAP_WINDOW_MS
        val count = if (withinWindow) state.count + 1 else 1
        return if (count >= TAPS_TO_REVEAL) {
            TapResult(TapState(), revealedNow = true, remaining = 0)
        } else {
            TapResult(
                TapState(count, nowMs),
                revealedNow = false,
                remaining = TAPS_TO_REVEAL - count
            )
        }
    }
}
