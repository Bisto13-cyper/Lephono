package com.lephono.bisto.core

/**
 * 1.9.26 item 1.4: pure Default-Messages decision from Android's two
 * actual state sources.
 *
 * Root cause this replaces: Role.isDefaultSms consulted ONLY
 * Telephony.Sms.getDefaultSmsPackage, never
 * RoleManager.isRoleHeld(ROLE_SMS) — the authoritative state since
 * Android 10 (minSdk 29) and the very role the request intent asks
 * for. On builds where the legacy default-package value lags the role
 * grant (or vice versa), Lephono kept showing "not default" and
 * re-offering the request after the owner had already granted it.
 * The dialer check already OR-ed its two sources; SMS now does too.
 *
 * Held when EITHER source says Lephono is the default. The request is
 * shown only when genuinely not held and the role exists on this
 * device; nothing here ever auto-requests or repeats a prompt.
 */
object SmsRoleState {

    data class Decision(
        val held: Boolean,
        val showRequest: Boolean,
        val roleAvailable: Boolean
    )

    /**
     * [roleHeld] is RoleManager.isRoleHeld(ROLE_SMS), or null when the
     * RoleManager itself was unavailable. [defaultSmsPackage] is
     * Telephony.Sms.getDefaultSmsPackage (may be null).
     */
    fun decide(
        roleHeld: Boolean?,
        defaultSmsPackage: String?,
        ownPackage: String,
        roleAvailable: Boolean
    ): Decision {
        val held = roleHeld == true ||
            (ownPackage.isNotBlank() && defaultSmsPackage == ownPackage)
        return Decision(
            held = held,
            showRequest = !held && roleAvailable,
            roleAvailable = roleAvailable
        )
    }
}
