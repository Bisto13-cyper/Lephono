package com.lephono.bisto.core

/**
 * 1.9.28 item 7: call-forwarding manager, pure logic.
 *
 * Forwarding is a supplementary service (GSM 22.030 MMI), not USSD:
 *  - unconditional 21, busy 67, no-reply 61, unreachable 62
 *  - `**21*<number>#` register + activate, `*21*<number>#` activate,
 *    `*21#` re-activate the registered number, `#21#` deactivate
 *    (registration kept), `##21#` erase, `*#21#` interrogate/status.
 *
 * Honesty rules, because Android gives an app no public API to read the
 * forwarding state back (`TelephonyManager.getCallForwardingOption` is
 * not public, and `sendUssdRequest` rejects these codes — see
 * [UssdRouting], which sends them to Telecom's MMI handling):
 *  - the network's answer is shown by the system's MMI dialog; Lephono
 *    does not receive it, so Lephono must never claim "forwarding is
 *    ON/OFF" from having sent a code. The store only remembers what was
 *    last *sent*, labelled as such.
 *  - [parseResponse] classifies a response text only when the wording
 *    is unambiguous (some carriers/OEMs surface one); anything else is
 *    [NetworkState.UNKNOWN] with the raw text kept for display.
 */
object CallForwarding {

    enum class Kind(val serviceCode: String) {
        UNCONDITIONAL("21"),
        BUSY("67"),
        NO_REPLY("61"),
        UNREACHABLE("62")
    }

    enum class Action {
        /** `**<kind>*<number>#` — register the number and switch on. */
        REGISTER_AND_ACTIVATE,

        /** `*<kind>*<number>#`, or `*<kind>#` with no number. */
        ACTIVATE,

        /** `#<kind>#` — switch off, keep the registered number. */
        DEACTIVATE,

        /** `##<kind>#` — switch off and forget the registered number. */
        ERASE,

        /** `*#<kind>#` — ask the network; the answer is the system's. */
        QUERY
    }

    /** What a network response actually proves. Never guessed. */
    enum class NetworkState { ACTIVE, INACTIVE, UNKNOWN }

    data class ParsedResponse(
        val state: NetworkState,
        /** Forward-to number named in the response, when one is present. */
        val forwardedTo: String?,
        /** The response exactly as received (trimmed), for display. */
        val raw: String
    )

    /** No-reply ring delay the network accepts, in seconds (5..30, step 5). */
    val NO_REPLY_DELAYS = listOf(5, 10, 15, 20, 25, 30)

    /**
     * A forwarding target as it may appear inside an MMI code: optional
     * leading `+`, then 3..15 digits (ITU E.164 caps at 15; short
     * carrier/voicemail targets can be as short as 3). Spaces, dashes
     * and parentheses the owner typed are dropped; Arabic-Indic digits
     * become ASCII via [Phones.digits]. Null when it is not a target.
     */
    fun normalizeTarget(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        // Anything that is not a digit, separator or a leading + makes
        // this not-a-number (letters, *, # would corrupt the code).
        val body = trimmed.removePrefix("+").removePrefix("\uFF0B")
        if (body.any { ch ->
                !ch.isDigit() && ch !in " -().\u00A0"
            }
        ) {
            return null
        }
        val digits = Phones.digits(body)
        if (digits.length !in 3..15) return null
        val plus = trimmed.startsWith("+") || trimmed.startsWith("\uFF0B")
        return if (plus) "+$digits" else digits
    }

    /**
     * The MMI code for [action] on [kind], or null when the inputs
     * cannot form one (activate/register without a valid [target],
     * a no-reply [delaySeconds] the network would reject, …).
     * [delaySeconds] only applies to [Kind.NO_REPLY] activation.
     * Every returned code round-trips through [Phones.ussdCode], so it
     * can never degrade into a voice call to a fragment of itself.
     */
    fun code(
        kind: Kind,
        action: Action,
        target: String? = null,
        delaySeconds: Int? = null
    ): String? {
        val sc = kind.serviceCode
        val built = when (action) {
            Action.QUERY -> "*#$sc#"
            Action.DEACTIVATE -> "#$sc#"
            Action.ERASE -> "##$sc#"
            Action.ACTIVATE, Action.REGISTER_AND_ACTIVATE -> {
                val number = target?.let { normalizeTarget(it) }
                if (target != null && number == null) return null
                if (action == Action.REGISTER_AND_ACTIVATE && number == null) {
                    return null
                }
                if (delaySeconds != null &&
                    (kind != Kind.NO_REPLY || delaySeconds !in NO_REPLY_DELAYS)
                ) {
                    return null
                }
                val prefix = if (action == Action.REGISTER_AND_ACTIVATE) {
                    "**"
                } else {
                    "*"
                }
                buildString {
                    append(prefix).append(sc)
                    if (number != null) {
                        append('*').append(number)
                        if (delaySeconds != null) {
                            append('*').append(delaySeconds)
                        }
                    }
                    append('#')
                }
            }
        }
        return Phones.ussdCode(built)
    }

    // Wording that unambiguously means OFF. Checked before the ON
    // markers because "not forwarded" contains "forwarded".
    private val INACTIVE_MARKERS = listOf(
        "not forwarded", "forwarding disabled", "forwarding inactive",
        "forwarding is off", "forwarding off", "not active",
        "deactivated", "erased", "not registered",
        "غير مفع", "غير مفعل", "تم إلغاء التحويل", "الغاء التحويل",
        "إلغاء التحويل", "التحويل غير",
        "deaktiviert", "nicht aktiv", "ausgeschaltet", "gelöscht"
    )

    private val ACTIVE_MARKERS = listOf(
        "forwarded to", "forwarding active", "forwarding enabled",
        "forwarding is on", "forwarding on", "activated",
        "يتم التحويل", "التحويل مفع", "تم تفعيل التحويل", "تحويل إلى",
        "تحويل الى", "weiterleitung aktiv", "aktiviert",
        "umgeleitet auf", "weitergeleitet an"
    )

    private val NUMBER_IN_TEXT = Regex("""\+?\d[\d\s\-()]{2,}\d""")

    /**
     * Classify a network response [text]. Only clear wording yields
     * ACTIVE/INACTIVE; everything else (including blank, "MMI code
     * started", carrier prose we do not recognise) stays UNKNOWN.
     * A named forward-to number is extracted only when the state is
     * ACTIVE — a number in an OFF/unknown message proves nothing.
     */
    fun parseResponse(text: String): ParsedResponse {
        val raw = text.trim()
        if (raw.isEmpty()) return ParsedResponse(NetworkState.UNKNOWN, null, raw)
        val lower = raw.lowercase()
        val state = when {
            INACTIVE_MARKERS.any { it in lower } -> NetworkState.INACTIVE
            ACTIVE_MARKERS.any { it in lower } -> NetworkState.ACTIVE
            else -> NetworkState.UNKNOWN
        }
        val forwardedTo = if (state == NetworkState.ACTIVE) {
            NUMBER_IN_TEXT.findAll(raw)
                .mapNotNull { normalizeTarget(it.value) }
                .firstOrNull { Phones.digits(it).length >= 7 }
        } else {
            null
        }
        return ParsedResponse(state, forwardedTo, raw)
    }
}
