package com.lephono.bisto.platform

import android.annotation.SuppressLint
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telecom.TelecomManager
import android.telephony.ServiceState
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.UssdDiagnosis
import com.lephono.bisto.core.UssdDiagnosisMapper
import com.lephono.bisto.core.UssdProblem
import com.lephono.bisto.core.UssdRoute
import com.lephono.bisto.core.UssdRouting
import com.lephono.bisto.core.UssdHistoryEntry
import com.lephono.bisto.core.UssdSimSelection
import com.lephono.bisto.data.Prefs
import com.lephono.bisto.data.UssdHistoryStore

/**
 * USSD through [TelephonyManager.sendUssdRequest], not ACTION_CALL, so a code
 * never lands in the call log and the carrier's reply comes back to Lephono
 * instead of a system dialog.
 *
 * The request goes out on the line the owner picked on the dialpad
 * ([send]'s `subId`, via `createForSubscriptionId`). Auto (null) is
 * resolved by core/UssdSimSelection (app default > system default
 * voice subscription > only line); several lines with no reliable
 * automatic choice returns [Result.NeedsSimChoice] so the UI asks —
 * a code is never sent on a guessed SIM and never, on any path,
 * reinterpreted as a normal voice call (1.9.26 item 1.5). Plain USSD
 * failures are reported, not auto-handed to Telecom placeCall;
 * supplementary-service MMI goes to Telecom MMI handling directly,
 * and the explicit system-dialer button only prefills plain USSD in
 * another dialer (ACTION_DIAL) for the owner to send there.
 *
 * Limits, honestly: `sendUssdRequest` is single-shot — there is no public
 * API to keep a USSD session open and answer a menu inside it. [sendReply]
 * therefore sends the reply as a brand-new request, which some carriers
 * accept as a menu answer and others treat as an unknown code. When that
 * fails, [openInSystemDialer] hands the original code to the system dialer,
 * whose privileged session can walk the menu properly.
 *
 * Some carriers never call back at all, so every request also arms a
 * [TIMEOUT_MS] timer and reports [Result.TimedOut] instead of hanging.
 * The callback fires exactly once, on the main thread.
 */
object Ussd {

    const val TIMEOUT_MS = 30_000L

    // Android allows ONE USSD request at a time; a second while one is
    // pending fails immediately with -1, which looks like a carrier
    // rejection. Guard in-flight (main thread only, like the callbacks).
    private var inFlight = false

    sealed class Result {
        /** The carrier answered. [text] may be blank on some networks. */
        data class Response(val text: String) : Result()

        /** The network refused: [failure] is the mapped TelephonyManager code. */
        data class Failed(val failure: Phones.UssdFailure, val failureCode: Int) : Result()

        /** No answer within [TIMEOUT_MS]; the request may still land later. */
        object TimedOut : Result()

        /** CALL_PHONE is not granted; ask for it, or use [openInSystemDialer]. */
        object PermissionDenied : Result()

        /** Not a complete USSD code (see [Phones.ussdCode]); nothing was sent. */
        object InvalidCode : Result()

        /** Menu reply was empty or held non-diallable characters. */
        object InvalidReply : Result()

        /**
         * Could not send at all; [problem] says why (no telephony, SIM
         * inactive, radio off, platform restriction, …) so the UI never
         * has to guess. See core/UssdDiagnosis.kt.
         */
        data class Unavailable(val problem: UssdProblem) : Result()

        /** Handed to the system dialer (service codes, which the public
         *  sendUssdRequest API cannot run). Nothing more will arrive. */
        object HandedOff : Result()

        /**
         * Auto SIM, several active lines, no reliable automatic
         * choice: the UI must show the SIM picker and re-send with the
         * picked subscription. Nothing was sent or dialled.
         */
        object NeedsSimChoice : Result()
    }

    fun hasCallPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

    /** False on devices with no telephony hardware (some tablets). */
    fun hasTelephony(context: Context): Boolean = try {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
    } catch (t: Throwable) {
        true
    }

    /**
     * The diagnosis for a failure [Result], or null for Response/HandedOff.
     * One mapping for every surface (dialpad, codes vault) so a failure is
     * named the same way everywhere.
     */
    fun diagnosisOf(result: Result): UssdDiagnosis? = when (result) {
        is Result.Response ->
            if (result.text.isBlank()) {
                UssdDiagnosisMapper.of(UssdProblem.EMPTY_RESPONSE)
            } else {
                null
            }
        is Result.Failed -> UssdDiagnosisMapper.fromFailureCode(result.failureCode)
        Result.TimedOut -> UssdDiagnosisMapper.of(UssdProblem.TIMED_OUT)
        Result.PermissionDenied ->
            UssdDiagnosisMapper.of(UssdProblem.PERMISSION_MISSING)
        Result.InvalidCode -> UssdDiagnosisMapper.of(UssdProblem.INVALID_INPUT)
        Result.InvalidReply -> UssdDiagnosisMapper.of(UssdProblem.INVALID_REPLY)
        is Result.Unavailable -> UssdDiagnosisMapper.of(result.problem)
        Result.HandedOff -> null
        Result.NeedsSimChoice ->
            UssdDiagnosisMapper.of(UssdProblem.SIM_CHOICE_REQUIRED)
    }

    /**
     * Resolve Auto to a determined subscription (see
     * core/UssdSimSelection). Manual picks pass through untouched.
     */
    // activeSubscriptionInfoList is permission-gated on some builds;
    // a refusal is caught and treated as "line list unreadable".
    @SuppressLint("MissingPermission")
    fun resolveSim(context: Context, subId: Int?): UssdSimSelection.Decision {
        val available = try {
            val sm = context.getSystemService(SubscriptionManager::class.java)
            val list = sm?.activeSubscriptionInfoList
            list?.map { it.subscriptionId }.orEmpty()
        } catch (t: Throwable) {
            emptyList()
        }
        val appDefault = try {
            Prefs(context).load().defaultSimSubId
        } catch (t: Throwable) {
            -1
        }
        val systemDefault = try {
            SubscriptionManager.getDefaultVoiceSubscriptionId()
                .takeIf { SubscriptionManager.isValidSubscriptionId(it) } ?: -1
        } catch (t: Throwable) {
            -1
        }
        return UssdSimSelection.resolve(
            explicitSubId = subId,
            appDefaultSubId = appDefault,
            systemDefaultSubId = systemDefault,
            available = available
        )
    }

    /**
     * Send a complete USSD [code] (e.g. `*100#`) on [subId]'s line, or the
     * default voice line when [subId] is null / negative (Auto).
     */
    fun send(context: Context, code: String, subId: Int?, onResult: (Result) -> Unit) {
        val normalized = Phones.ussdCode(code)
        if (normalized == null) {
            record(context, code.trim(), subId, "invalid code")
            onResult(Result.InvalidCode)
            return
        }
        // Auto must become a determined subscription before anything
        // is sent or handed off; with several lines and no reliable
        // choice the owner picks (Result.NeedsSimChoice), for MMI too.
        val sim = resolveSim(context, subId)
        if (sim.ask) {
            record(context, normalized, subId, "sim choice required")
            onResult(Result.NeedsSimChoice)
            return
        }
        if (UssdRouting.routeFor(normalized) != UssdRoute.SEND_REQUEST) {
            // Supplementary-service MMI / call-forwarding / hidden service
            // codes: sendUssdRequest rejects these (-1, or -3 on Android
            // 17 QPR2). Telecom MMI handling is how the stock dialer runs
            // them, so go straight there instead of failing first.
            val opened = openInSystemDialer(context, normalized, sim.subId)
            onResult(
                if (opened) {
                    Result.HandedOff
                } else {
                    // Hidden service code and even the system dialer would
                    // not take it: an Android platform restriction, named.
                    Result.Unavailable(UssdProblem.PLATFORM_RESTRICTED)
                }
            )
            return
        }
        request(context, normalized, sim.subId, onResult)
    }

    /**
     * Answer a USSD menu. See the class doc: this is a new single-shot
     * request carrying only [reply] (usually a digit), not a continuation of
     * the original session, because Android exposes no session to continue.
     */
    fun sendReply(
        context: Context,
        reply: String,
        subId: Int?,
        originalCode: String? = null,
        onResult: (Result) -> Unit
    ) {
        val text = Phones.ussdReply(reply)
        if (text == null) {
            record(context, reply.trim(), subId, "invalid reply")
            onResult(Result.InvalidReply)
            return
        }
        val sim = resolveSim(context, subId)
        if (sim.ask) {
            record(context, text, subId, "sim choice required")
            onResult(Result.NeedsSimChoice)
            return
        }
        // A failed reply is reported, never auto-re-run as a call;
        // originalCode stays in the signature for UI/history symmetry.
        request(context, text, sim.subId, onResult)
    }

    /**
     * Legacy shape kept for the codes screen: response text, or null for any
     * failure, on the default line.
     */
    fun send(context: Context, code: String, onResult: (String?) -> Unit) {
        send(context, code, subId = null) { result ->
            onResult((result as? Result.Response)?.text)
        }
    }

    /**
     * Hand [code] to the system dialer — by route, never as a voice
     * call (1.9.26 item 1.5):
     *  - Plain carrier USSD and hidden service codes: ACTION_DIAL
     *    prefill in ANOTHER dialer only. The owner presses send there
     *    and that dialer's privileged session runs the code. There is
     *    deliberately no Telecom placeCall / ACTION_CALL here: that is
     *    how a USSD code surfaced as a normal call in Lephono's own
     *    in-call screen. No other dialer -> false (honest failure).
     *  - Supplementary-service MMI: Telecom's own MMI handling via
     *    placeCall, which is the correct stock-dialer path for these
     *    codes, pinned to the picked line's phone account. A picked
     *    line that cannot be mapped to an account is NOT run on a
     *    guessed line; it degrades to the ACTION_DIAL prefill.
     * The `#` is percent-encoded or the URI parser treats it as a
     * fragment and dials `*100`. Returns false when nothing opened.
     */
    // Guarded by hasCallPermission() + try/catch below.
    @SuppressLint("MissingPermission")
    fun openInSystemDialer(
        context: Context,
        code: String,
        subId: Int? = null,
        confirmOnly: Boolean = false
    ): Boolean {
        // Incomplete codes are refused outright: handing "*100" to Telecom
        // would voice-dial 100, the exact bug the code path exists to avoid.
        val normalized = Phones.ussdCode(code) ?: return false
        val uri = Uri.parse("tel:" + Uri.encode(normalized))
        val handle = subId?.takeIf { it >= 0 }?.let {
            try {
                Lines.phoneAccountHandleFor(context, it)
            } catch (t: Throwable) {
                null
            }
        }
        val route = UssdRouting.routeFor(normalized)
        var opened = false
        if (route == UssdRoute.TELECOM_MMI && !confirmOnly &&
            hasCallPermission(context) &&
            (subId == null || subId < 0 || handle != null)
        ) {
            try {
                val telecom = context.getSystemService(TelecomManager::class.java)
                if (telecom != null) {
                    val extras = Bundle()
                    if (handle != null) {
                        extras.putParcelable(
                            TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle
                        )
                    }
                    telecom.placeCall(uri, extras)
                    opened = true
                }
            } catch (t: Throwable) {
                // fall through to the prefill below
            }
        }
        if (!opened) {
            opened = startDialIntent(context, Intent.ACTION_DIAL, uri, handle)
        }
        record(
            context, normalized, subId,
            if (opened) "opened in system dialer" else "system dialer unavailable"
        )
        return opened
    }

    /**
     * Start an ACTION_DIAL prefill pinned to a dialer that is NOT
     * Lephono, so the handoff cannot loop back into our own dialpad
     * (where pressing call would just re-run the same failing path).
     * No other dialer -> false, an honest failure the UI can name.
     */
    private fun startDialIntent(
        context: Context,
        action: String,
        uri: Uri,
        handle: android.telecom.PhoneAccountHandle?
    ): Boolean {
        val base = Intent(action, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (handle != null) {
            base.putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
        }
        val other = try {
            @Suppress("DEPRECATION")
            context.packageManager.queryIntentActivities(base, 0)
                .map { it.activityInfo.packageName }
                .firstOrNull { it != context.packageName }
        } catch (t: Throwable) {
            null
        }
        val attempts = listOfNotNull(
            other?.let { Intent(base).setPackage(it) }
        )
        for (intent in attempts) {
            try {
                context.startActivity(intent)
                return true
            } catch (t: Throwable) {
                // try the next shape
            }
        }
        return false
    }

    private fun record(context: Context, code: String, subId: Int?, result: String) {
        val label = subId?.takeIf { it >= 0 }?.let {
            try {
                Lines.labelFor(context, it, "SIM")
            } catch (t: Throwable) {
                "SIM"
            }
        } ?: "Auto"
        UssdHistoryStore.record(
            context,
            UssdHistoryEntry(code, subId ?: -1, label, System.currentTimeMillis(), result)
        )
    }

    private fun describe(result: Result): String = when (result) {
        is Result.Response -> result.text.ifBlank { "empty response" }
        is Result.Failed -> "failed (${result.failure}, code ${result.failureCode})"
        Result.TimedOut -> "timed out"
        Result.PermissionDenied -> "call permission denied"
        Result.InvalidCode -> "invalid code"
        Result.InvalidReply -> "invalid reply"
        is Result.Unavailable -> "unavailable (${result.problem})"
        Result.HandedOff -> "opened in system dialer"
        Result.NeedsSimChoice -> "sim choice required"
    }

    private fun request(
        context: Context,
        code: String,
        subId: Int?,
        onResult: (Result) -> Unit
    ) {
        if (inFlight) {
            val result = Result.Unavailable(UssdProblem.SESSION_BUSY)
            record(context, code, subId, describe(result))
            onResult(result)
            return
        }
        // Pre-flight diagnosis (Batch 6): name the blocker before sending
        // instead of collapsing everything into one generic failure.
        val preflight = UssdDiagnosisMapper.preflight(
            codeValid = true, // send()/sendReply() already validated
            hasCallPermission = hasCallPermission(context),
            hasTelephony = hasTelephony(context),
            chosenSimActive = subId == null || subId < 0 ||
                isActiveSubscription(context, subId),
            radioOff = isRadioOff(context, subId)
        )
        if (preflight != null) {
            val result: Result = when (preflight.problem) {
                UssdProblem.PERMISSION_MISSING -> Result.PermissionDenied
                else -> Result.Unavailable(preflight.problem)
            }
            record(context, code, subId, describe(result))
            onResult(result)
            return
        }
        val tm = telephonyFor(context, subId)
        if (tm == null) {
            // Chosen SIM vanished between the check and here, or the
            // platform refused to bind to it.
            val result = Result.Unavailable(
                if (subId != null && subId >= 0) {
                    UssdProblem.SIM_INACTIVE
                } else {
                    UssdProblem.NO_TELEPHONY
                }
            )
            record(context, code, subId, describe(result))
            onResult(result)
            return
        }
        val handler = Handler(Looper.getMainLooper())
        var delivered = false
        inFlight = true
        fun deliver(result: Result) {
            // Callback and timeout both run on the main looper, so this flag
            // needs no synchronisation; it just makes delivery exactly-once.
            if (delivered) return
            delivered = true
            inFlight = false
            handler.removeCallbacksAndMessages(null)
            record(context, code, subId, describe(result))
            // No automatic fallback (1.9.26 item 1.5): a failed plain
            // USSD is reported with its diagnosis. The old -1/-2 ->
            // Telecom placeCall hand-off could surface the code as a
            // normal voice call; the system-dialer prefill stays an
            // explicit owner tap in the failure dialog.
            onResult(result)
        }
        handler.postDelayed({ deliver(Result.TimedOut) }, TIMEOUT_MS)
        try {
            @Suppress("DEPRECATION")
            tm.sendUssdRequest(code, object : TelephonyManager.UssdResponseCallback() {
                override fun onReceiveUssdResponse(
                    telephonyManager: TelephonyManager?,
                    request: String?,
                    response: CharSequence?
                ) {
                    deliver(Result.Response(response?.toString().orEmpty()))
                }

                override fun onReceiveUssdResponseFailed(
                    telephonyManager: TelephonyManager?,
                    request: String?,
                    failureCode: Int
                ) {
                    deliver(Result.Failed(Phones.ussdFailure(failureCode), failureCode))
                }
            }, handler)
        } catch (t: SecurityException) {
            deliver(Result.PermissionDenied)
        } catch (t: IllegalArgumentException) {
            // The platform itself judged the code malformed.
            deliver(Result.InvalidCode)
        } catch (t: UnsupportedOperationException) {
            deliver(Result.Unavailable(UssdProblem.PLATFORM_RESTRICTED))
        } catch (t: Throwable) {
            deliver(Result.Unavailable(UssdProblem.UNKNOWN))
        }
    }

    /**
     * TelephonyManager bound to [subId], else to the default voice
     * subscription, else the unbound one. `createForSubscriptionId` throws
     * for a subscription that no longer exists, hence the fallbacks.
     */
    private fun telephonyFor(context: Context, subId: Int?): TelephonyManager? {
        val base = context.getSystemService(TelephonyManager::class.java) ?: return null
        val wanted = subId?.takeIf { it >= 0 } ?: try {
            SubscriptionManager.getDefaultVoiceSubscriptionId()
                .takeIf { SubscriptionManager.isValidSubscriptionId(it) }
        } catch (t: Throwable) {
            null
        }
        if (wanted == null) return base
        // A chosen SIM that is no longer active must fail loudly (the UI then
        // offers the other SIM) instead of silently sending on the default
        // line, which is how a balance code landed on the wrong carrier.
        if (subId != null && subId >= 0 && !isActiveSubscription(context, wanted)) {
            return null
        }
        return try {
            base.createForSubscriptionId(wanted)
        } catch (t: Throwable) {
            if (subId != null && subId >= 0) null else base
        }
    }

    /**
     * True only when the chosen line's radio is definitely off (airplane
     * mode). Anything unknown — no READ_PHONE_STATE, OEM quirk — counts as
     * on, so we never block a send that might have worked; the carrier
     * callback then diagnoses it instead.
     */
    // Wrapped in try/catch; unknown counts as on.
    @SuppressLint("MissingPermission")
    private fun isRadioOff(context: Context, subId: Int?): Boolean {
        return try {
            val base = context.getSystemService(TelephonyManager::class.java)
                ?: return false
            val tm = if (subId != null && subId >= 0) {
                base.createForSubscriptionId(subId)
            } else {
                base
            }
            tm.serviceState?.state == ServiceState.STATE_POWER_OFF
        } catch (t: Throwable) {
            false
        }
    }

    /** True when [subId] is an active subscription; unknown (no permission
     *  to list them) counts as active so we never block a valid send. */
    // Wrapped in try/catch; unknown counts as active.
    @SuppressLint("MissingPermission")
    private fun isActiveSubscription(context: Context, subId: Int): Boolean {
        return try {
            val sm = context.getSystemService(SubscriptionManager::class.java)
                ?: return true
            val active = sm.activeSubscriptionInfoList ?: return true
            active.any { it.subscriptionId == subId }
        } catch (t: Throwable) {
            true
        }
    }
}
