package com.lephono.bisto.platform

import android.content.Context
import android.os.Build
import android.telephony.SmsManager

object SmsSender {

    fun send(context: Context, address: String, body: String): Boolean {
        if (address.isBlank() || body.isBlank()) return false
        return try {
            val sms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            } ?: return false
            val parts = sms.divideMessage(body)
            if (parts.size <= 1) {
                sms.sendTextMessage(address, null, body, null, null)
            } else {
                sms.sendMultipartTextMessage(address, null, parts, null, null)
            }
            true
        } catch (t: Throwable) {
            false
        }
    }
}
