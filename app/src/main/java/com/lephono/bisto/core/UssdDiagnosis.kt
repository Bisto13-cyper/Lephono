package com.lephono.bisto.core

/**
 * Why a USSD attempt did not produce a carrier answer (Batch 6, spec §8).
 *
 * Every failure path in platform/Ussd maps to exactly one of these so the UI
 * can say what actually went wrong — invalid input, missing permission, an
 * unsupported device, a dead SIM, no service, a carrier rejection, or an
 * Android platform restriction — instead of one generic "did not answer".
 * Pure Kotlin: the mapping is unit-tested without Android.
 */
enum class UssdProblem {
    /** Not a complete USSD code (nothing was sent). */
    INVALID_INPUT,

    /** Menu reply was empty / not diallable characters. */
    INVALID_REPLY,

    /** CALL_PHONE not granted. */
    PERMISSION_MISSING,

    /** Device has no telephony hardware/service at all. */
    NO_TELEPHONY,

    /** The chosen SIM is no longer an active subscription. */
    SIM_INACTIVE,

    /** Radio off / airplane mode / no service on the chosen line. */
    NO_SERVICE,

    /** Carrier answered with an error (USSD_RETURN_FAILURE, -1). */
    CARRIER_REJECTED,

    /** No USSD service on this line (USSD_ERROR_SERVICE_UNAVAIL, -2). */
    SERVICE_UNAVAILABLE,

    /**
     * Android will not run this through the public API (hidden service
     * codes, OEM restriction); the system dialer is the supported path.
     */
    PLATFORM_RESTRICTED,

    /** No callback within the timeout; the request may still land. */
    TIMED_OUT,

    /** Another USSD request is still in flight (Android allows one). */
    SESSION_BUSY,

    /** Carrier answered, but with an empty message. */
    EMPTY_RESPONSE,

    /**
     * Auto SIM with several active lines and no reliable automatic
     * choice (no manual pick, no app default, no system default voice
     * subscription): the owner must pick a SIM first (1.9.26 item
     * 1.5). Nothing was sent, and nothing was voice-dialled.
     */
    SIM_CHOICE_REQUIRED,

    /** Anything else; [UssdDiagnosis.failureCode] carries the raw code. */
    UNKNOWN
}

/** A diagnosed USSD failure plus which recoveries make sense to offer. */
data class UssdDiagnosis(
    val problem: UssdProblem,
    /** Raw TelephonyManager failure code when the carrier/platform gave one. */
    val failureCode: Int? = null
) {
    /** Trying the other SIM can plausibly help (carrier/line problems). */
    val canRetryOtherSim: Boolean
        get() = problem in setOf(
            UssdProblem.CARRIER_REJECTED,
            UssdProblem.SERVICE_UNAVAILABLE,
            UssdProblem.NO_SERVICE,
            UssdProblem.SIM_INACTIVE,
            UssdProblem.TIMED_OUT,
            UssdProblem.SESSION_BUSY,
            UssdProblem.EMPTY_RESPONSE,
            UssdProblem.UNKNOWN
        )

    /**
     * Handing the code to the system dialer (Telecom) can plausibly help.
     * Not offered for invalid input (Telecom would voice-dial the digits)
     * or a device with no telephony at all.
     */
    val canOpenSystemDialer: Boolean
        get() = problem !in setOf(
            UssdProblem.INVALID_INPUT,
            UssdProblem.INVALID_REPLY,
            UssdProblem.NO_TELEPHONY,
            // Picking a SIM is the fix; the system dialer would face
            // the same unanswered choice.
            UssdProblem.SIM_CHOICE_REQUIRED
        )
}

/** Pure failure-code -> diagnosis mapping (spec §8: never silent, always named). */
object UssdDiagnosisMapper {

    // TelephonyManager.USSD_RETURN_FAILURE / USSD_ERROR_SERVICE_UNAVAIL.
    // Kept as literals so core stays Android-free; Phones.ussdFailure uses
    // the same values and the tests pin both.
    const val CODE_RETURN_FAILURE = -1
    const val CODE_SERVICE_UNAVAIL = -2

    // Android 17 QPR2: call-forwarding codes via sendUssdRequest fail with
    // USSD_ERROR_NOT_ALLOWED unless the app is exempt (carrier privileges,
    // system, call-screening/device-policy role). Google's mitigation is
    // ACTION_DIAL with explicit user confirmation.
    const val CODE_NOT_ALLOWED = -3

    fun fromFailureCode(failureCode: Int): UssdDiagnosis = UssdDiagnosis(
        problem = when (failureCode) {
            CODE_RETURN_FAILURE -> UssdProblem.CARRIER_REJECTED
            CODE_SERVICE_UNAVAIL -> UssdProblem.SERVICE_UNAVAILABLE
            CODE_NOT_ALLOWED -> UssdProblem.PLATFORM_RESTRICTED
            else -> UssdProblem.UNKNOWN
        },
        failureCode = failureCode
    )

    fun of(problem: UssdProblem): UssdDiagnosis = UssdDiagnosis(problem)

    /**
     * Pre-flight diagnosis from facts the platform layer gathered, in
     * priority order, or null when nothing blocks sending. Keeping the
     * ordering here makes it testable: permission beats SIM state beats
     * service state, because fixing a later problem first changes nothing
     * while an earlier one stands.
     */
    fun preflight(
        codeValid: Boolean,
        hasCallPermission: Boolean,
        hasTelephony: Boolean,
        chosenSimActive: Boolean,
        radioOff: Boolean
    ): UssdDiagnosis? = when {
        !codeValid -> of(UssdProblem.INVALID_INPUT)
        !hasTelephony -> of(UssdProblem.NO_TELEPHONY)
        !hasCallPermission -> of(UssdProblem.PERMISSION_MISSING)
        !chosenSimActive -> of(UssdProblem.SIM_INACTIVE)
        radioOff -> of(UssdProblem.NO_SERVICE)
        else -> null
    }
}


/** How a code should be run first. Pure, so routing is unit-tested. */
enum class UssdRoute {
    /** Plain carrier USSD (*100#): sendUssdRequest, reply in Lephono. */
    SEND_REQUEST,

    /**
     * Supplementary-service MMI (*#21#, #21#, ##002#, **21*num#) and
     * call-forwarding activation: not USSD at all. sendUssdRequest
     * rejects these with -1 (or -3 on Android 17 QPR2 for forwarding);
     * Telecom's own MMI handling is the path the stock dialer uses.
     */
    TELECOM_MMI,

    /** Hidden service code (*#*#4636#*#*): system dialer only. */
    SYSTEM_DIALER
}

object UssdRouting {
    // Call-forwarding service codes (GSM 22.030): 21/61/62/67/004/002...
    private val FORWARDING = Regex("""^\*(21|61|62|67|004|002|72|73|74)(\*.*)?#$""")

    fun routeFor(normalizedCode: String): UssdRoute = when {
        normalizedCode.startsWith("*#*#") -> UssdRoute.SYSTEM_DIALER
        normalizedCode.startsWith("*#") -> UssdRoute.TELECOM_MMI
        normalizedCode.startsWith("#") -> UssdRoute.TELECOM_MMI
        normalizedCode.startsWith("**") -> UssdRoute.TELECOM_MMI
        FORWARDING.matches(normalizedCode) -> UssdRoute.TELECOM_MMI
        else -> UssdRoute.SEND_REQUEST
    }

    /**
     * After sendUssdRequest fails, may Lephono AUTOMATICALLY hand the
     * code to Telecom/system dialer? 1.9.26 item 1.5: never. The old
     * -1/-2 -> Telecom placeCall fallback is how a plain USSD code
     * could surface as a normal voice call (Lephono is usually the
     * default dialer, so Telecom handed the "call" straight back to
     * its in-call screen when the stack did not MMI-intercept it).
     * A failed plain USSD is reported with its diagnosis; handing it
     * to the system dialer stays an explicit owner tap, and even then
     * only as an ACTION_DIAL prefill for plain USSD (see
     * platform/Ussd.openInSystemDialer). Supplementary-service MMI
     * never reaches sendUssdRequest at all: [routeFor] sends it to
     * Telecom MMI handling directly, which is where it belongs.
     */
    fun autoFallback(
        @Suppress("UNUSED_PARAMETER") failureCode: Int
    ): UssdRoute? = null
}

/**
 * 1.9.26 item 1.5: which subscription a USSD/MMI code runs on.
 *
 * Root cause this replaces: Auto (null) fell through to the default
 * voice subscription when one existed and otherwise to the UNBOUND
 * TelephonyManager — on a dual-SIM phone set to "ask every time"
 * there is no default voice subscription, so the request went out on
 * whatever line the platform picked (or failed), and the failure then
 * auto-fell-back to Telecom placeCall, i.e. a voice-call surface.
 *
 * Priority: explicit manual pick (preserved even if the active list
 * cannot confirm it — the platform then fails honestly as
 * SIM_INACTIVE instead of silently switching carrier) > app-wide
 * default SIM > system default voice subscription > the only active
 * line. Several active lines with none of those is [Decision.ask]:
 * the UI shows the SIM picker; nothing is sent and nothing is dialled.
 * With no readable active list (permission) and no manual pick, the
 * system default is used when known, else the unbound manager as
 * before — Android itself then has a single/no line to choose.
 */
object UssdSimSelection {

    enum class Source { EXPLICIT, APP_DEFAULT, SYSTEM_DEFAULT, SINGLE, UNKNOWN, ASK }

    data class Decision(val subId: Int?, val source: Source) {
        val ask: Boolean get() = source == Source.ASK
    }

    fun resolve(
        explicitSubId: Int?,
        appDefaultSubId: Int,
        systemDefaultSubId: Int,
        available: List<Int>
    ): Decision {
        val lines = available.distinct().filter { it >= 0 }
        if (explicitSubId != null && explicitSubId >= 0) {
            return Decision(explicitSubId, Source.EXPLICIT)
        }
        if (appDefaultSubId in lines) {
            return Decision(appDefaultSubId, Source.APP_DEFAULT)
        }
        if (systemDefaultSubId in lines) {
            return Decision(systemDefaultSubId, Source.SYSTEM_DEFAULT)
        }
        return when {
            lines.size == 1 -> Decision(lines[0], Source.SINGLE)
            lines.size > 1 -> Decision(null, Source.ASK)
            // No readable line list: trust a known system default,
            // else let the unbound TelephonyManager decide (single
            // SIM / no telephony is diagnosed elsewhere).
            systemDefaultSubId >= 0 ->
                Decision(systemDefaultSubId, Source.SYSTEM_DEFAULT)
            appDefaultSubId >= 0 ->
                Decision(appDefaultSubId, Source.APP_DEFAULT)
            else -> Decision(null, Source.UNKNOWN)
        }
    }
}
