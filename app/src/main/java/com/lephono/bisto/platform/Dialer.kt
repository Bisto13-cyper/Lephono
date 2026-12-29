package com.lephono.bisto.platform

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import com.lephono.bisto.core.ContactStyle
import com.lephono.bisto.data.Prefs

/**
 * Three tiers, in order: TelecomManager when Lephono holds the dialer role, then
 * ACTION_CALL, then ACTION_DIAL. The last one always works, which is why the app is
 * usable before the role is granted.
 *
 * Dual-SIM: pass [place]'s `subId` (e.g. a contact's remembered
 * [ContactStyle.lineSubId], or the line picked on the dialpad) and the call goes out
 * on that subscription when it can be mapped to a PhoneAccountHandle (see [Lines]).
 * With no subId the account handle is deliberately omitted on multi-account phones,
 * so the system default / account picker decides instead of Lephono silently forcing
 * the first SIM, which is what the old code did.
 */
object Dialer {

    /**
     * Place a call to [number]. [subId] is a SubscriptionManager subscription id, or
     * null / -1 for "system default". [speaker] starts the call on speakerphone.
     * Returns false only when no tier could even start.
     */
    fun place(
        context: Context,
        number: String,
        subId: Int? = null,
        speaker: Boolean = false
    ): Boolean {
        // Explicit per-call/per-contact line wins; otherwise the
        // owner's Lephono default call SIM (Settings > Phone > SIM)
        // applies. It was saved but read nowhere, so the setting did
        // nothing. -1/Auto with no default leaves the system choice.
        val wantedSubId = subId?.takeIf { it >= 0 }
            ?: try {
                Prefs(context).load().defaultSimSubId.takeIf { it >= 0 }
            } catch (t: Throwable) {
                null
            }
        // A USSD/MMI code must never reach the digit-stripping below: *100#
        // would become a voice call to "100". The dialpad sends codes through
        // Ussd.send itself; anything code-shaped that still arrives here (a
        // dial-intent prefill, a saved code) goes through
        // Ussd.openInSystemDialer, which by route either runs true MMI via
        // Telecom or only prefills plain USSD in another dialer — never a
        // normal voice call (1.9.26 item 1.5).
        if (com.lephono.bisto.core.Phones.isCode(number)) {
            return Ussd.openInSystemDialer(context, number, wantedSubId)
        }
        // tel: must carry digits only. A number straight from the provider has spaces and
        // dashes, and a space in a tel: URI makes the dialer refuse the intent, which is
        // what made the call button look dead.
        val raw = number.trim()
        val digits = com.lephono.bisto.core.Phones.digits(raw)
        if (digits.isEmpty()) return false
        val clean = if (raw.startsWith("+")) "+$digits" else digits
        val uri = Uri.fromParts("tel", clean, null)

        val handle: PhoneAccountHandle? = wantedSubId?.let {
            try {
                Lines.phoneAccountHandleFor(context, it)
            } catch (t: Throwable) {
                null
            }
        }

        val canCall = ContextCompat.checkSelfPermission(
            context, Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
        val canReadState = ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        if (canCall && canReadState && Role.isDialer(context)) {
            try {
                val tm = context.getSystemService(TelecomManager::class.java)
                if (tm != null) {
                    val bundle = Bundle()
                    val account = handle ?: singleAccountOrNull(tm, wantedSubId)
                    if (account != null) {
                        bundle.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, account)
                    }
                    if (speaker) {
                        bundle.putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, true)
                    }
                    tm.placeCall(uri, bundle)
                    return true
                }
            } catch (t: Throwable) {
                // fall through to the intents below
            }
        }

        try {
            val intent = Intent(Intent.ACTION_CALL, uri)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // Harmless if the receiving dialer ignores it; honoured by some.
            if (handle != null) {
                intent.putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
            }
            if (speaker) {
                intent.putExtra(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, true)
            }
            context.startActivity(intent)
            return true
        } catch (t: Throwable) {
        }

        return try {
            context.startActivity(
                Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        } catch (t: Throwable) {
            false
        }
    }

    /** Call using a contact's remembered line, if it has one. */
    fun place(context: Context, number: String, style: ContactStyle?): Boolean =
        place(context, number, subId = style?.lineSubId?.takeIf { it >= 0 })

    /**
     * Only pin an account implicitly when there is exactly one to pin. When the owner
     * asked for a specific line that could not be mapped, pin nothing: the system
     * account picker (STATE_SELECT_PHONE_ACCOUNT, handled in the in-call screen) is a
     * better outcome than silently dialling on the wrong SIM.
     */
    @android.annotation.SuppressLint("MissingPermission")
    private fun singleAccountOrNull(
        tm: TelecomManager,
        wantedSubId: Int?
    ): PhoneAccountHandle? {
        if (wantedSubId != null) return null
        return try {
            val accounts = tm.callCapablePhoneAccounts.orEmpty()
            if (accounts.size == 1) accounts[0] else null
        } catch (t: Throwable) {
            null
        }
    }
}
