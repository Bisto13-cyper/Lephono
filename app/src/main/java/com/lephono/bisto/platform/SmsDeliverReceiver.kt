package com.lephono.bisto.platform

import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.Telephony

/**
 * Part of the default-SMS contract. While Lephono holds ROLE_SMS the platform stops
 * writing incoming texts itself, so this receiver is what puts them in the store.
 */
class SmsDeliverReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val messages = try {
            Telephony.Sms.Intents.getMessagesFromIntent(intent)
        } catch (t: Throwable) {
            return
        }
        val body = StringBuilder()
        var address = ""
        var date = System.currentTimeMillis()
        for (m in messages) {
            address = m.originatingAddress ?: address
            body.append(m.messageBody ?: "")
            date = m.timestampMillis
        }
        if (address.isBlank()) return
        val values = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, address)
            put(Telephony.Sms.BODY, body.toString())
            put(Telephony.Sms.DATE, date)
            put(Telephony.Sms.READ, 0)
            put(Telephony.Sms.SEEN, 0)
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
        }
        try {
            context.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, values)
        } catch (t: Throwable) {
        }
    }
}
