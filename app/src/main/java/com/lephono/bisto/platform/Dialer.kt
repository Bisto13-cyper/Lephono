package com.lephono.bisto.platform

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat

/**
 * Three tiers, in order: TelecomManager when Lephono holds the dialer role, then
 * ACTION_CALL, then ACTION_DIAL. The last one always works, which is why the app is
 * usable before the role is granted.
 */
object Dialer {

    fun place(context: Context, number: String): Boolean {
        // tel: must carry digits only. A number straight from the provider has spaces and
        // dashes, and a space in a tel: URI makes the dialer refuse the intent, which is
        // what made the call button look dead.
        val raw = number.trim()
        val digits = com.lephono.bisto.core.Phones.digits(raw)
        if (digits.isEmpty()) return false
        val clean = if (raw.startsWith("+")) "+$digits" else digits
        val uri = Uri.fromParts("tel", clean, null)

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
                    @Suppress("DEPRECATION")
                    val accounts = tm.callCapablePhoneAccounts
                    accounts?.firstOrNull()?.let {
                        bundle.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, it)
                    }
                    tm.placeCall(uri, bundle)
                    return true
                }
            } catch (t: Throwable) {
                // fall through to the intents below
            }
        }

        try {
            context.startActivity(
                Intent(Intent.ACTION_CALL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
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
}
