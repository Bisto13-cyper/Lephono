package com.lephono.bisto.platform

import android.app.Service
import android.content.Intent
import android.os.IBinder

/**
 * Part of the default-SMS contract: the quick reply Android offers on an incoming call.
 * The destination arrives as the intent data (sms:/smsto:) or in EXTRA_EMAIL, the words
 * in EXTRA_TEXT.
 */
class RespondViaMessageService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        val targets = ArrayList<String>()
        intent?.getStringArrayExtra(Intent.EXTRA_EMAIL)?.let { targets.addAll(it) }
        intent?.data?.schemeSpecificPart?.let { targets.add(it) }
        for (t in targets) {
            if (t.isNotBlank() && text.isNotBlank()) {
                SmsSender.send(this, t, text)
            }
        }
        stopSelf(startId)
        return START_NOT_STICKY
    }
}
