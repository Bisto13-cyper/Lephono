package com.lephono.bisto.platform

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.lephono.bisto.core.Phones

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
            onResult(Result.InvalidCode)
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
        val text = reply.trim()
        if (text.isEmpty() || text.any { it !in '0'..'9' && it != '*' && it != '#' && it != '+' }) {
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
    fun openInSystemDialer(context: Context, code: String, subId: Int? = null): Boolean {
        val normalized = Phones.ussdCode(code) ?: code.trim()
        if (normalized.isEmpty()) return false
        val uri = Uri.parse("tel:" + Uri.encode(normalized))
        val handle = subId?.takeIf { it >= 0 }?.let {
            try {
                Lines.phoneAccountHandleFor(context, it)
            } catch (t: Throwable) {
                null
            }
        }
        if (hasCallPermission(context)) {
            try {
                val intent = Intent(Intent.ACTION_CALL, uri)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (handle != null) {
                    intent.putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                }
                context.startActivity(intent)
                return true
            } catch (t: Throwable) {
                // fall through to ACTION_DIAL below
            }
        }
        return try {
            val intent = Intent(Intent.ACTION_DIAL, uri)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (handle != null) {
                intent.putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
            }
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            false
        }
    }

    private fun request(
        context: Context,
        code: String,
        subId: Int?,
        onResult: (Result) -> Unit
    ) {
        if (!hasCallPermission(context)) {
            onResult(Result.PermissionDenied)
            return
        }
        val tm = telephonyFor(context, subId)
        if (tm == null) {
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
        return try {
            base.createForSubscriptionId(wanted) ?: base
        } catch (t: Throwable) {
            base
        }
    }
}
