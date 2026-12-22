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

    /** Carrier answered, but with an empty message. */
    EMPTY_RESPONSE,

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
            UssdProblem.NO_TELEPHONY
        )
}

/** Pure failure-code -> diagnosis mapping (spec §8: never silent, always named). */
object UssdDiagnosisMapper {

    // TelephonyManager.USSD_RETURN_FAILURE / USSD_ERROR_SERVICE_UNAVAIL.
    // Kept as literals so core stays Android-free; Phones.ussdFailure uses
    // the same values and the tests pin both.
    const val CODE_RETURN_FAILURE = -1
    const val CODE_SERVICE_UNAVAIL = -2

    fun fromFailureCode(failureCode: Int): UssdDiagnosis = UssdDiagnosis(
        problem = when (failureCode) {
            CODE_RETURN_FAILURE -> UssdProblem.CARRIER_REJECTED
            CODE_SERVICE_UNAVAIL -> UssdProblem.SERVICE_UNAVAILABLE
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
