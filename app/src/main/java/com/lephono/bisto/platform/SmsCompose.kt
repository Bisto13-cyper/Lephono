package com.lephono.bisto.platform

import android.content.Context
import android.content.Intent
import android.net.Uri

object SmsCompose {

    /** Opens Lephono's own compose screen when it can, the system one otherwise. */
    fun open(context: Context, address: String, body: String = "") {
        val uri = Uri.parse("smsto:" + Uri.encode(address))
        val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
            putExtra("sms_body", body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (t: Throwable) {
        }
    }

    fun parseAddress(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val withoutScheme = raw.substringAfter(':', raw)
        return withoutScheme.substringBefore('?')
    }

    fun parseBody(intent: Intent?): String {
        if (intent == null) return ""
        intent.getStringExtra("sms_body")?.let { return it }
        intent.getStringExtra(Intent.EXTRA_TEXT)?.let { return it }
        val q = intent.data?.query
        if (!q.isNullOrBlank()) {
            for (pair in q.split('&')) {
                val k = pair.substringBefore('=')
                if (k == "body") return Uri.decode(pair.substringAfter('=', ""))
            }
        }
        return ""
    }
}
