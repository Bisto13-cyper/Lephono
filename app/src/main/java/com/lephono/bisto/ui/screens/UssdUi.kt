package com.lephono.bisto.ui.screens

import android.content.Context
import com.lephono.bisto.R
import com.lephono.bisto.core.UssdDiagnosis
import com.lephono.bisto.core.UssdProblem

/**
 * Localized, distinct message for every diagnosed USSD failure (Batch 6).
 * Shared by the dialpad dialog and the codes vault so the same failure is
 * always named the same way, with the next step that can actually help.
 */
internal fun ussdProblemMessage(context: Context, diagnosis: UssdDiagnosis): String =
    when (diagnosis.problem) {
        UssdProblem.INVALID_INPUT -> context.getString(R.string.ussd_incomplete)
        UssdProblem.INVALID_REPLY -> context.getString(R.string.b6_ussd_invalid_reply)
        UssdProblem.PERMISSION_MISSING -> context.getString(R.string.b6_ussd_permission)
        UssdProblem.NO_TELEPHONY -> context.getString(R.string.b6_ussd_no_telephony)
        UssdProblem.SIM_INACTIVE -> context.getString(R.string.b6_ussd_sim_inactive)
        UssdProblem.NO_SERVICE -> context.getString(R.string.b6_ussd_no_service)
        UssdProblem.CARRIER_REJECTED ->
            context.getString(R.string.b6_ussd_carrier_rejected)
        UssdProblem.SERVICE_UNAVAILABLE ->
            context.getString(R.string.b6_ussd_service_unavailable)
        UssdProblem.PLATFORM_RESTRICTED ->
            context.getString(R.string.b6_ussd_platform_restricted)
        UssdProblem.TIMED_OUT -> context.getString(R.string.b6_ussd_timeout)
        UssdProblem.SESSION_BUSY -> context.getString(R.string.ussd_session_busy)
        UssdProblem.SIM_CHOICE_REQUIRED ->
            context.getString(R.string.ussd_choose_sim_body)
        UssdProblem.EMPTY_RESPONSE -> context.getString(R.string.b6_ussd_empty_response)
        UssdProblem.UNKNOWN -> context.getString(
            R.string.b6_ussd_unknown_code, diagnosis.failureCode ?: 0
        )
    }
