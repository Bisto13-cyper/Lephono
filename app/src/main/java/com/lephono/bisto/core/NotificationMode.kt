package com.lephono.bisto.core

/**
 * How incoming message notifications present (Batch 6, spec §9).
 *
 * - [POPUP]: heads-up banner that peeks over the current app. This is the
 *   strongest presentation Android allows a message notification; a true
 *   full-screen takeover is reserved by the platform for calls and alarms,
 *   so Lephono does not attach a full-screen intent to texts.
 * - [BUBBLES]: Messenger-style floating chat bubble (Android 11+, and the
 *   system bubble setting for the app must allow it).
 * - [STANDARD]: regular notification in the shade/status bar, no peek.
 *
 * Incoming *calls* keep their own presentation styles (full / top banner /
 * square card, data/Prefs.incomingStyle) — this mode governs messages, and
 * call notifications only where Android's full-screen-intent rules apply.
 */
enum class NotificationMode {
    POPUP, BUBBLES, STANDARD;

    companion object {
        fun fromName(name: String?): NotificationMode? =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) }

        /**
         * Pre-Batch-6 behaviour: the Android-Bubbles opt-in toggle (default
         * on) on a high-importance channel. Existing users keep that until
         * they pick a mode explicitly.
         */
        fun legacyDefault(androidBubblesEnabled: Boolean): NotificationMode =
            if (androidBubblesEnabled) BUBBLES else STANDARD
    }
}

/** Why the chosen mode could not be honoured and [NotificationMode.STANDARD] (or nothing) applies. */
enum class NotificationFallback {
    NONE,

    /** Notifications are off for the app (permission / system toggle). */
    NOTIFICATIONS_DISABLED,

    /** Bubbles need Android 11+; this device is older. */
    BUBBLES_UNSUPPORTED_API,

    /** System bubble setting for the app/channel is off. */
    BUBBLES_DISABLED_SYSTEM,

    /** The user lowered the popup channel's importance, so it cannot peek. */
    POPUP_CHANNEL_QUIET
}

/** The mode that will actually be used, and why it differs from the choice. */
data class NotificationModeResolution(
    val chosen: NotificationMode,
    val effective: NotificationMode,
    val fallback: NotificationFallback
) {
    val fellBack: Boolean get() = fallback != NotificationFallback.NONE
}

/**
 * The user's system-level bubble preference for the app
 * (NotificationManager.getBubblePreference, Android 11+), mapped by the
 * platform layer so this file stays Android-free.
 */
enum class BubbleSystemPreference {
    /** No notification from the app may bubble. */
    NONE,

    /** Every properly configured bubble notification may bubble. */
    ALL,

    /** Only conversations/channels the user selected may bubble. */
    SELECTED,

    /** Unreadable/unknown: treated as not allowed, never as allowed. */
    UNKNOWN
}

/**
 * Pure fallback resolution (spec §9: explain unavailability, fall back
 * sensibly, never claim to force what Android forbids). The platform layer
 * gathers the facts; this decides. Unit-tested without Android.
 *
 * [NotificationModeResolution.effective] is what will actually present
 * right now; Settings shows that, not merely the stored choice. Posting
 * is separate: when BUBBLES is chosen on Android 11+ the notification is
 * still sent bubble-configured so Android can offer its bubble button /
 * honour a later allowance, even while [effective] honestly reports
 * STANDARD until the user allows bubbles.
 */
object NotificationModes {

    /** Bubbles are stable from Android 11 (API 30). */
    const val BUBBLES_MIN_SDK = 30

    /** NotificationManager.IMPORTANCE_HIGH; heads-up peek needs at least this. */
    const val IMPORTANCE_HIGH = 4

    /**
     * Will Android actually float a bubble for the messages channel now?
     * Mirrors the platform's own gate: Android 11+, the app bubble
     * preference, and the channel state (canBubble for SELECTED,
     * allowBubbles != OFF for ALL). A blocked channel (importance NONE)
     * cannot bubble. Anything unknown answers false: Lephono must not
     * claim bubbles are enabled when Android would reject them.
     */
    fun bubblesAllowedBySystem(
        sdkInt: Int,
        preference: BubbleSystemPreference,
        channelCanBubble: Boolean,
        channelAllowBubblesOff: Boolean,
        channelImportance: Int
    ): Boolean {
        if (sdkInt < BUBBLES_MIN_SDK) return false
        if (channelImportance <= 0) return false // IMPORTANCE_NONE: blocked
        return when (preference) {
            BubbleSystemPreference.NONE,
            BubbleSystemPreference.UNKNOWN -> false
            BubbleSystemPreference.ALL -> !channelAllowBubblesOff
            BubbleSystemPreference.SELECTED -> channelCanBubble
        }
    }

    fun resolve(
        chosen: NotificationMode,
        sdkInt: Int,
        notificationsEnabled: Boolean,
        bubblesAllowedBySystem: Boolean,
        popupChannelImportance: Int
    ): NotificationModeResolution {
        if (!notificationsEnabled) {
            return NotificationModeResolution(
                chosen, NotificationMode.STANDARD,
                NotificationFallback.NOTIFICATIONS_DISABLED
            )
        }
        return when (chosen) {
            NotificationMode.STANDARD -> NotificationModeResolution(
                chosen, NotificationMode.STANDARD, NotificationFallback.NONE
            )
            NotificationMode.BUBBLES -> when {
                sdkInt < BUBBLES_MIN_SDK -> NotificationModeResolution(
                    chosen, NotificationMode.STANDARD,
                    NotificationFallback.BUBBLES_UNSUPPORTED_API
                )
                !bubblesAllowedBySystem -> NotificationModeResolution(
                    chosen, NotificationMode.STANDARD,
                    NotificationFallback.BUBBLES_DISABLED_SYSTEM
                )
                else -> NotificationModeResolution(
                    chosen, NotificationMode.BUBBLES, NotificationFallback.NONE
                )
            }
            NotificationMode.POPUP ->
                if (popupChannelImportance >= IMPORTANCE_HIGH) {
                    NotificationModeResolution(
                        chosen, NotificationMode.POPUP, NotificationFallback.NONE
                    )
                } else {
                    NotificationModeResolution(
                        chosen, NotificationMode.STANDARD,
                        NotificationFallback.POPUP_CHANNEL_QUIET
                    )
                }
        }
    }
}
