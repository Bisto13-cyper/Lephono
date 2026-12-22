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
 * Pure fallback resolution (spec §9: explain unavailability, fall back
 * sensibly, never claim to force what Android forbids). The platform layer
 * gathers the facts; this decides. Unit-tested without Android.
 */
object NotificationModes {

    /** Bubbles are stable from Android 11 (API 30). */
    const val BUBBLES_MIN_SDK = 30

    /** NotificationManager.IMPORTANCE_HIGH; heads-up peek needs at least this. */
    const val IMPORTANCE_HIGH = 4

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
