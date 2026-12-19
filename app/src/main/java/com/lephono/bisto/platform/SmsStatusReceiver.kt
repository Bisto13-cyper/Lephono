package com.lephono.bisto.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Part of the default-SMS contract: delivery reports. Kept quiet in this build. */
class SmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
    }
}
