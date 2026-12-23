package com.lephono.bisto.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.lephono.bisto.core.SendState
import com.lephono.bisto.data.OutgoingMessages
import com.lephono.bisto.data.SmsEvents
import com.lephono.bisto.data.SmsRepo

/**
 * Receives the per-part sentIntent and deliveryIntent results requested by
 * [SmsSender]: RESULT_OK or an SmsManager RESULT_ERROR_* code in
 * [getResultCode]. Results are applied to the persisted outgoing record
 * (stale attempts and unknown clientIds are ignored — the receiver is
 * exported for the default-SMS contract, so an unrecognised broadcast
 * changes nothing) and mirrored onto the provider row: SENT / FAILED type,
 * and STATUS_COMPLETE only when a delivery report confirms receipt.
 * "Delivered" therefore never appears without that confirmation.
 *
 * The manifest also routes the platform SMS_DELIVERED action here for the
 * default-SMS contract; those broadcasts carry no clientId (Lephono's own
 * delivery intents use [SmsSender.ACTION_DELIVERED]) and are ignored.
 */
class SmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val clientId = intent.getStringExtra(SmsSender.EXTRA_CLIENT_ID) ?: return
        val attempt = intent.getIntExtra(SmsSender.EXTRA_ATTEMPT, -1)
        if (attempt < 0) return
        when (intent.action) {
            SmsSender.ACTION_SENT -> onSent(context, clientId, attempt)
            SmsSender.ACTION_DELIVERED -> onDelivered(context, clientId, attempt)
            else -> Unit
        }
    }

    private fun onSent(context: Context, clientId: String, attempt: Int) {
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
        SmsEvents.emit(
            SmsEvents.Change(
                SmsEvents.Kind.STATUS,
                threadId = updated.threadId,
                messageId = updated.providerId,
                address = updated.address
            )
        )
    }

    private fun onDelivered(context: Context, clientId: String, attempt: Int) {
        val updated = OutgoingMessages.applyDeliveryResult(
            context, clientId, attempt, resultCode
        ) ?: return
        if (updated.delivered) {
            // Confirmed by the carrier's delivery report: only now may the
            // provider row (and the UI) say Delivered.
            SmsRepo(context).markDelivered(updated.providerId)
        }
        SmsEvents.emit(
            SmsEvents.Change(
                SmsEvents.Kind.STATUS,
                threadId = updated.threadId,
                messageId = updated.providerId,
                address = updated.address
            )
        )
    }
}
