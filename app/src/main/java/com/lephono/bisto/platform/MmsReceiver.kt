package com.lephono.bisto.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony

/**
 * Part of the default-SMS contract: the WAP push receiver must exist for the platform to
 * grant ROLE_SMS. Lephono does not handle MMS, so this acknowledges and drops the push;
 * with Lephono as the SMS app an MMS will not be shown or stored, and no notification
 * pretends otherwise. Settings says so before the role is granted.
 */
class MmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        // Deliberately nothing: no MMS download/store exists to hand this to.
    }
}
