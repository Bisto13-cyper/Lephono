package com.lephono.bisto.platform

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import com.lephono.bisto.core.PendingMessage
import com.lephono.bisto.core.SendFailure
import com.lephono.bisto.core.SendState
import com.lephono.bisto.data.MessageMetaStore
import com.lephono.bisto.data.OutgoingMessages
import com.lephono.bisto.data.Prefs
import com.lephono.bisto.data.SmsEvents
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
 *  3. a per-part deliveryIntent is requested (MessageMetaStore
 *     `delivery_reports`, default on): "Delivered" is shown only when the
 *     carrier's delivery report comes back RESULT_OK for every part. A
 *     carrier that never reports leaves the message at Sent — honest, and
 *     turning the pref off requests no report at all.
 *
 * SIM selection: callers may pass an explicit subscription id; otherwise
 * the Settings default SMS SIM applies, otherwise the system default SMS
 * subscription. The subscription actually used is recorded on the
 * PendingMessage and the provider row; -1 means Android named none.
 */
object SmsSender {

    const val ACTION_SENT = "com.lephono.bisto.SMS_SENT_RESULT"
    const val ACTION_DELIVERED = "com.lephono.bisto.SMS_DELIVERED_RESULT"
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
    fun send(
        context: Context,
        address: String,
        body: String,
        subscriptionId: Int? = null
    ): Boolean = sendTracked(
        context, -1L, address, body, subscriptionId = subscriptionId
    ) is Result.Accepted

    /**
     * Send and track. [subscriptionId]: null = Settings default SMS SIM,
     * else the system default; -1 = force the system default SMS
     * subscription; >= 0 = send from exactly that SIM (a SIM that is no
     * longer active fails honestly instead of silently using another).
     */
    fun sendTracked(
        context: Context,
        threadId: Long,
        address: String,
        body: String,
        clientId: String = newClientId(),
        subscriptionId: Int? = null
    ): Result {
        val now = System.currentTimeMillis()
        val record = PendingMessage(
            clientId = clientId,
            threadId = threadId,
            address = address,
            body = body,
            date = now,
            subscriptionId = resolveSubscriptionId(context, subscriptionId)
        )
        if (address.isBlank() || body.isBlank()) {
            return reject(context, record, SendFailure.INVALID_DESTINATION)
        }
        val providerId = SmsRepo(context).insertOutgoing(
            address, body, now, Telephony.Sms.MESSAGE_TYPE_OUTBOX,
            record.subscriptionId
        )
        return dispatch(context, record.copy(providerId = providerId))
    }

    /**
     * The subscription a send will use: explicit choice, else Settings
     * default SMS SIM, else the system default SMS subscription. -1 when
     * Android names none (single-SIM devices still name one; -1 is the
     * honest "unknown", recorded as such).
     */
    fun resolveSubscriptionId(context: Context, requested: Int?): Int {
        if (requested != null && requested >= 0) return requested
        if (requested == null) {
            val pref = try {
                Prefs(context).load().defaultSmsSimSubId
            } catch (t: Throwable) {
                -1
            }
            if (pref >= 0) return pref
        }
        return try {
            val id = SubscriptionManager.getDefaultSmsSubscriptionId()
            if (SubscriptionManager.isValidSubscriptionId(id)) id else -1
        } catch (t: Throwable) {
            -1
        }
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
        val sms = smsManager(context, record.subscriptionId)
            ?: return reject(context, record, SendFailure.NO_SERVICE)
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
        val deliveryIntents = ArrayList<PendingIntent>(parts.size)
        val wantDelivery = try {
            MessageMetaStore.deliveryReports(context)
        } catch (t: Throwable) {
            false
        }
        for (index in parts.indices) {
            sentIntents.add(
                statusPendingIntent(context, sending, index, ACTION_SENT)
            )
            deliveryIntents.add(
                statusPendingIntent(context, sending, index, ACTION_DELIVERED)
            )
        }
        return try {
            if (parts.size == 1) {
                sms.sendTextMessage(
                    sending.address, null, sending.body, sentIntents[0],
                    if (wantDelivery) deliveryIntents[0] else null
                )
            } else {
                sms.sendMultipartTextMessage(
                    sending.address, null, parts, sentIntents,
                    if (wantDelivery) deliveryIntents else null
                )
            }
            SmsEvents.emit(
                SmsEvents.Change(
                    SmsEvents.Kind.OUTGOING,
                    threadId = sending.threadId,
                    messageId = sending.providerId,
                    address = sending.address
                )
            )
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
        SmsEvents.emit(
            SmsEvents.Change(
                SmsEvents.Kind.STATUS,
                threadId = failed.threadId,
                messageId = failed.providerId,
                address = failed.address
            )
        )
        return Result.Rejected(failed, failure)
    }

    private fun failureFor(t: Throwable): SendFailure = when (t) {
        is SecurityException -> SendFailure.PERMISSION
        is IllegalArgumentException -> SendFailure.INVALID_DESTINATION
        else -> SendFailure.GENERIC
    }

    private fun statusPendingIntent(
        context: Context,
        record: PendingMessage,
        partIndex: Int,
        action: String
    ): PendingIntent {
        val kind = if (action == ACTION_DELIVERED) "delivered" else "sent"
        val intent = Intent(context, SmsStatusReceiver::class.java).apply {
            this.action = action
            // PendingIntent equality ignores extras, so the identity must
            // live in the data URI: one per message + attempt + part.
            data = Uri.parse(
                "lephono-sms://$kind/${record.clientId}/${record.attempt}/$partIndex"
            )
            putExtra(EXTRA_CLIENT_ID, record.clientId)
            putExtra(EXTRA_ATTEMPT, record.attempt)
        }
        val seed = if (action == ACTION_DELIVERED) 7 else 0
        return PendingIntent.getBroadcast(
            context,
            (record.clientId.hashCode() * 31 + record.attempt) * 31 +
                partIndex + seed,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * SmsManager bound to [subscriptionId] when one is known. A chosen SIM
     * that Android refuses (removed/inactive) returns null so the send
     * fails honestly instead of silently leaving from the other SIM; only
     * an unknown subscription (-1) uses the system default manager.
     */
    private fun smsManager(context: Context, subscriptionId: Int): SmsManager? {
        val base = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        } ?: return null
        if (subscriptionId < 0) return base
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return base
        return try {
            base.createForSubscriptionId(subscriptionId)
        } catch (t: Throwable) {
            null
        }
    }

    /** RESULT_OK re-exported for the receiver's readability. */
    const val RESULT_OK = Activity.RESULT_OK
}
