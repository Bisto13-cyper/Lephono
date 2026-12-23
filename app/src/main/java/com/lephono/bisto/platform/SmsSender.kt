package com.lephono.bisto.platform

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import com.lephono.bisto.core.PendingMessage
import com.lephono.bisto.core.SendFailure
import com.lephono.bisto.core.SendState
import com.lephono.bisto.data.OutgoingMessages
import com.lephono.bisto.data.Prefs
import com.lephono.bisto.data.SmsRepo

/**
 * Outgoing SMS (1.9.18). Previously this called SmsManager with null
 * sent/delivery intents and stored nothing: SmsManager does not write to
 * the Telephony provider, and while Lephono holds the SMS role the
 * platform does not either — so every sent message disappeared on refresh
 * and no failure could ever be reported.
 *
 * Now a send is tracked end to end:
 *  1. an OUTBOX row is inserted in the provider (best effort; refused when
 *     Lephono is not the default SMS app) and a local [PendingMessage]
 *     record is persisted in SENDING state;
 *  2. SmsManager gets a per-part sentIntent addressed to
 *     [SmsStatusReceiver] carrying clientId + attempt, so the asynchronous
 *     result (RESULT_OK or a RESULT_ERROR_*) drives Sent/Failed;
 *  3. no deliveryIntent is requested, so nothing ever claims "Delivered".
 */
object SmsSender {

    const val ACTION_SENT = "com.lephono.bisto.SMS_SENT_RESULT"
    const val EXTRA_CLIENT_ID = "client_id"
    const val EXTRA_ATTEMPT = "attempt"

    sealed interface Result {
        /** Handed to SmsManager; final state arrives via sentIntent. */
        data class Accepted(val record: PendingMessage) : Result

        /** Refused synchronously; the record is already persisted FAILED. */
        data class Rejected(val record: PendingMessage, val failure: SendFailure) : Result
    }

    fun newClientId(): String =
        System.currentTimeMillis().toString(36) + "-" +
            (0..0xFFFFFF).random().toString(36)

    /**
     * Legacy entry point (SmsSendActivity, RespondViaMessageService):
     * still tracked/persisted, true only when SmsManager accepted it.
     */
    fun send(context: Context, address: String, body: String): Boolean =
        sendTracked(context, -1L, address, body) is Result.Accepted

    fun sendTracked(
        context: Context,
        threadId: Long,
        address: String,
        body: String,
        clientId: String = newClientId()
    ): Result {
        val now = System.currentTimeMillis()
        val record = PendingMessage(
            clientId = clientId,
            threadId = threadId,
            address = address,
            body = body,
            date = now
        )
        if (address.isBlank() || body.isBlank()) {
            return reject(context, record, SendFailure.INVALID_DESTINATION)
        }
        val providerId = SmsRepo(context).insertOutgoing(
            address, body, now, Telephony.Sms.MESSAGE_TYPE_OUTBOX
        )
        return dispatch(context, record.copy(providerId = providerId))
    }

    /** Re-send a FAILED record in place: same bubble, fresh attempt token. */
    fun retry(context: Context, failed: PendingMessage): Result {
        val retried = com.lephono.bisto.core.MessageSend.retry(
            failed, System.currentTimeMillis()
        )
        if (retried == failed) {
            return Result.Rejected(
                failed, failed.failure ?: SendFailure.GENERIC
            )
        }
        SmsRepo(context).updateOutgoingType(
            retried.providerId, Telephony.Sms.MESSAGE_TYPE_OUTBOX, retried.date
        )
        return dispatch(context, retried)
    }

    private fun dispatch(context: Context, record: PendingMessage): Result {
        val sms = smsManager(context)
            ?: return reject(context, record, SendFailure.GENERIC)
        val parts = try {
            sms.divideMessage(record.body)
        } catch (t: Throwable) {
            return reject(context, record, failureFor(t))
        }
        if (parts.isNullOrEmpty()) {
            return reject(context, record, SendFailure.INVALID_DESTINATION)
        }
        val sending = record.copy(
            state = SendState.SENDING,
            failure = null,
            partsTotal = parts.size,
            partsOk = 0
        )
        // Persist before handing to the radio: if the process dies between
        // here and the result, the bubble (and its stale-settle) survives.
        OutgoingMessages.put(context, sending)
        val sentIntents = ArrayList<PendingIntent>(parts.size)
        for (index in parts.indices) {
            sentIntents.add(sentPendingIntent(context, sending, index))
        }
        return try {
            if (parts.size == 1) {
                sms.sendTextMessage(
                    sending.address, null, sending.body, sentIntents[0], null
                )
            } else {
                sms.sendMultipartTextMessage(
                    sending.address, null, parts, sentIntents, null
                )
            }
            Result.Accepted(sending)
        } catch (t: Throwable) {
            reject(context, sending, failureFor(t))
        }
    }

    private fun reject(
        context: Context,
        record: PendingMessage,
        failure: SendFailure
    ): Result.Rejected {
        val failed = record.copy(state = SendState.FAILED, failure = failure)
        OutgoingMessages.put(context, failed)
        SmsRepo(context).updateOutgoingType(
            failed.providerId, Telephony.Sms.MESSAGE_TYPE_FAILED
        )
        return Result.Rejected(failed, failure)
    }

    private fun failureFor(t: Throwable): SendFailure = when (t) {
        is SecurityException -> SendFailure.PERMISSION
        is IllegalArgumentException -> SendFailure.INVALID_DESTINATION
        else -> SendFailure.GENERIC
    }

    private fun sentPendingIntent(
        context: Context,
        record: PendingMessage,
        partIndex: Int
    ): PendingIntent {
        val intent = Intent(context, SmsStatusReceiver::class.java).apply {
            action = ACTION_SENT
            // PendingIntent equality ignores extras, so the identity must
            // live in the data URI: one per message + attempt + part.
            data = Uri.parse(
                "lephono-sms://sent/${record.clientId}/${record.attempt}/$partIndex"
            )
            putExtra(EXTRA_CLIENT_ID, record.clientId)
            putExtra(EXTRA_ATTEMPT, record.attempt)
        }
        return PendingIntent.getBroadcast(
            context,
            (record.clientId.hashCode() * 31 + record.attempt) * 31 + partIndex,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun smsManager(context: Context): SmsManager? {
        val base = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        } ?: return null
        // Honour the Settings > SIM default SMS SIM when one is chosen.
        val subId = try {
            Prefs(context).load().defaultSmsSimSubId
        } catch (t: Throwable) {
            -1
        }
        return if (subId >= 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                base.createForSubscriptionId(subId)
            } catch (t: Throwable) {
                base
            }
        } else {
            base
        }
    }

    /** RESULT_OK re-exported for the receiver's readability. */
    const val RESULT_OK = Activity.RESULT_OK
}
