package com.lephono.bisto.platform

import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.lephono.bisto.data.BlocklistRepo
import com.lephono.bisto.data.Db

/**
 * Part of the default-SMS contract. While Lephono holds ROLE_SMS the platform stops
 * writing incoming texts itself, so this receiver is what puts them in the store.
 *
 * Blocked senders are dropped here and never stored: while Lephono is the default
 * messaging app this receiver is the only writer, so not inserting is a true SMS
 * block (same BlocklistRepo list the call-screening service rejects calls from).
 * Without the SMS role this receiver is not called and the system store wins.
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
        if (isBlockedSender(context, address)) return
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
            SmsBubbles.notifyIncoming(context, address, body.toString(), date)
        } catch (t: Throwable) {
        }
    }

    private fun isBlockedSender(context: Context, address: String): Boolean {
        var db: Db? = null
        return try {
            db = Db(context.applicationContext)
            BlocklistRepo(db).isBlocked(address)
        } catch (t: Throwable) {
            // A blocklist read failure must never swallow a real text.
            false
        } finally {
            try {
                db?.close()
            } catch (t: Throwable) {
            }
        }
    }
}
