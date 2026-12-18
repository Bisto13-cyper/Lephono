package com.lephono.bisto.platform

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

/**
 * USSD goes through sendUssdRequest, not ACTION_CALL, so a code never lands in the
 * call log. Carriers that do not answer leave the callback silent; the caller decides
 * what to show after the timeout.
 */
object Ussd {

    fun send(context: Context, code: String, onResult: (String?) -> Unit) {
        if (ContextCompat.checkSelfPermission(
                context, Manifest.permission.CALL_PHONE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            onResult(null)
            return
        }
        val tm = context.getSystemService(TelephonyManager::class.java)
        if (tm == null) {
            onResult(null)
            return
        }
        val handler = Handler(Looper.getMainLooper())
        try {
            @Suppress("DEPRECATION")
            tm.sendUssdRequest(code, object : TelephonyManager.UssdResponseCallback() {
                override fun onReceiveUssdResponse(
                    telephonyManager: TelephonyManager?,
                    request: String?,
                    response: CharSequence?
                ) {
                    onResult(response?.toString() ?: "")
                }

                override fun onReceiveUssdResponseFailed(
                    telephonyManager: TelephonyManager?,
                    request: String?,
                    failureCode: Int
                ) {
                    onResult(null)
                }
            }, handler)
        } catch (t: Throwable) {
            onResult(null)
        }
    }
}
