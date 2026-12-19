package com.lephono.bisto.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Part of the default-SMS contract: the WAP push receiver must exist for the platform to
 * grant ROLE_SMS. Lephono does not handle MMS, so this acknowledges and drops the push;
 * with Lephono as the SMS app an MMS will not be shown. Settings says so before the role
 * is granted.
 */
class MmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
    }
}
