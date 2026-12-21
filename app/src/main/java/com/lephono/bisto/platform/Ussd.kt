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
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.lephono.bisto.core.Phones
import com.lephono.bisto.core.UssdHistoryEntry
import com.lephono.bisto.data.UssdHistoryStore

/**
 * USSD through [TelephonyManager.sendUssdRequest], not ACTION_CALL, so a code
 * never lands in the call log and the carrier's reply comes back to Lephono
 * instead of a system dialog.
 *
 * The request goes out on the line the owner picked on the dialpad
 * ([send]'s `subId`, via `createForSubscriptionId`); Auto (null) uses the
 * default voice subscription, falling back to the plain TelephonyManager.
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

        /** No telephony service / the platform threw before sending. */
        object Unavailable : Result()

        /** Handed to the system dialer (service codes, which the public
         *  sendUssdRequest API cannot run). Nothing more will arrive. */
        object HandedOff : Result()
    }

    fun hasCallPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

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
        if (Phones.isServiceCode(normalized)) {
            val opened = openInSystemDialer(context, normalized, subId)
            onResult(if (opened) Result.HandedOff else Result.Unavailable)
            return
        }
        request(context, normalized, subId, onResult)
    }

    /**
     * Answer a USSD menu. See the class doc: this is a new single-shot
     * request carrying only [reply] (usually a digit), not a continuation of
     * the original session, because Android exposes no session to continue.
     */
    fun sendReply(context: Context, reply: String, subId: Int?, onResult: (Result) -> Unit) {
        val text = Phones.ussdReply(reply)
        if (text == null) {
            onResult(Result.InvalidCode)
            return
        }
        request(context, text, subId, onResult)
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
     * Hand [code] to the system dialer as `ACTION_CALL tel:*100%23` — the
     * `#` must be percent-encoded or the URI parser treats it as a fragment
     * and dials `*100`. Without CALL_PHONE this degrades to ACTION_DIAL,
     * which pre-fills the code for the owner to send. The picked line is
     * passed as a phone-account extra where it can be mapped; dialers that
     * ignore it use their own default. Returns false when nothing opened.
     */
    // Guarded by hasCallPermission() + try/catch below.
    @SuppressLint("MissingPermission")
    fun openInSystemDialer(context: Context, code: String, subId: Int? = null): Boolean {
        // Incomplete codes are refused outright: handing "*100" to Telecom
        // would voice-dial 100, the exact bug the code path exists to avoid.
        val normalized = Phones.ussdCode(code) ?: return false
        // '#' must be percent-encoded or the URI parser treats it as a
        // fragment and dials "*100" instead of running *100#.
        val uri = Uri.parse("tel:" + Uri.encode(normalized))
        val handle = subId?.takeIf { it >= 0 }?.let {
            try {
                Lines.phoneAccountHandleFor(context, it)
            } catch (t: Throwable) {
                null
            }
        }
        var opened = false
        if (hasCallPermission(context)) {
            // Telecom first: it runs the MMI/USSD code itself on the picked
            // phone account. A plain ACTION_CALL intent was the old fallback
            // and it resolves to Lephono itself (it declares ACTION_CALL and
            // is usually the default dialer), so the code just re-opened the
            // dialpad prefilled and never ran — "USSD doesn't work".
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
                // fall through to the intents below
            }
            if (!opened) {
                opened = startDialIntent(context, Intent.ACTION_CALL, uri, handle)
            }
        }
        if (!opened) {
            // No CALL_PHONE (or Telecom refused): prefill in another dialer.
            opened = startDialIntent(context, Intent.ACTION_DIAL, uri, handle)
        }
        record(
            context, normalized, subId,
            if (opened) "opened in system dialer" else "system dialer unavailable"
        )
        return opened
    }

    /**
     * Start a CALL/DIAL intent pinned to a dialer that is NOT Lephono, so the
     * fallback cannot loop back into our own dialpad. Unpinned only when no
     * other dialer exists (then ACTION_DIAL at least prefills the code).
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
            other?.let { Intent(base).setPackage(it) },
            if (other == null) base else null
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
        Result.Unavailable -> "unavailable on this line"
        Result.HandedOff -> "opened in system dialer"
    }

    private fun request(
        context: Context,
        code: String,
        subId: Int?,
        onResult: (Result) -> Unit
    ) {
        if (!hasCallPermission(context)) {
            record(context, code, subId, describe(Result.PermissionDenied))
            onResult(Result.PermissionDenied)
            return
        }
        val tm = telephonyFor(context, subId)
        if (tm == null) {
            record(context, code, subId, describe(Result.Unavailable))
            onResult(Result.Unavailable)
            return
        }
        val handler = Handler(Looper.getMainLooper())
        var delivered = false
        fun deliver(result: Result) {
            // Callback and timeout both run on the main looper, so this flag
            // needs no synchronisation; it just makes delivery exactly-once.
            if (delivered) return
            delivered = true
            handler.removeCallbacksAndMessages(null)
            record(context, code, subId, describe(result))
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
        } catch (t: Throwable) {
            deliver(Result.Unavailable)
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
