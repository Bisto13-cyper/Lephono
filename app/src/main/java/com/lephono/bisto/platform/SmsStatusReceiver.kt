package com.lephono.bisto.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.lephono.bisto.core.SendState
import com.lephono.bisto.data.OutgoingMessages
import com.lephono.bisto.data.SmsRepo

/**
 * Receives the per-part sentIntent results requested by [SmsSender]
 * (1.9.18): RESULT_OK or an SmsManager RESULT_ERROR_* code in
 * [getResultCode]. The result is applied to the persisted outgoing record
 * (stale attempts and unknown clientIds are ignored by
 * [OutgoingMessages.applyPartResult] — the receiver is exported for the
 * default-SMS contract, so an unrecognised broadcast changes nothing) and
 * mirrored onto the provider row as SENT / FAILED.
 *
 * The manifest also routes SMS_DELIVERED here for the default-SMS
 * contract; Lephono never requests delivery reports, so those broadcasts
 * carry no clientId and are ignored — nothing claims "Delivered".
 */
class SmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != SmsSender.ACTION_SENT) return
        val clientId = intent.getStringExtra(SmsSender.EXTRA_CLIENT_ID) ?: return
        val attempt = intent.getIntExtra(SmsSender.EXTRA_ATTEMPT, -1)
        if (attempt < 0) return
        val updated = OutgoingMessages.applyPartResult(
            context, clientId, attempt, resultCode
        ) ?: return
        when (updated.state) {
            SendState.SENT -> SmsRepo(context).updateOutgoingType(
                updated.providerId, Telephony.Sms.MESSAGE_TYPE_SENT
            )
            SendState.FAILED -> SmsRepo(context).updateOutgoingType(
                updated.providerId, Telephony.Sms.MESSAGE_TYPE_FAILED
            )
            SendState.SENDING -> Unit // multipart: more parts still out
        }
    }
}
