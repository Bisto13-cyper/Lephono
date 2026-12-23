package com.lephono.bisto.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SubscriptionManager
import com.lephono.bisto.data.BlocklistRepo
import com.lephono.bisto.data.ConversationMeta
import com.lephono.bisto.data.Db
import com.lephono.bisto.data.SmsEvents
import com.lephono.bisto.data.SmsRepo

/**
 * Part of the default-SMS contract. While Lephono holds ROLE_SMS the platform stops
 * writing incoming texts itself, so this receiver is what puts them in the store.
 *
 * Blocked senders are dropped here and never stored: while Lephono is the default
 * messaging app this receiver is the only writer, so not inserting is a true SMS
 * block (same BlocklistRepo list the call-screening service rejects calls from).
 * Without the SMS role this receiver is not called and the system store wins.
 *
 * On arrival it also: captures which SIM the text came in on when Android
 * says so (intent extras, see [subscriptionIdFrom]), guards against a
 * redelivered broadcast storing/notifying twice, emits [SmsEvents] so an
 * open conversation updates instantly, and posts the notification for the
 * exact thread.
 */
class SmsDeliverReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val messages = try {
            Telephony.Sms.Intents.getMessagesFromIntent(intent)
        } catch (t: Throwable) {
            return
        } ?: return
        if (messages.isEmpty()) return
        val body = StringBuilder()
        var address = ""
        var dateSent = 0L
        for (m in messages) {
            address = m.originatingAddress ?: address
            body.append(m.messageBody ?: "")
            if (m.timestampMillis > 0) dateSent = m.timestampMillis
        }
        if (address.isBlank()) return
        if (isBlockedSender(context, address)) return

        val text = body.toString()
        val now = System.currentTimeMillis()
        val repo = SmsRepo(context)
        // Redelivery guard: the same sender/body/SMSC timestamp already
        // stored moments ago is the same text broadcast twice, not a new
        // message — no second row, no second notification.
        if (repo.findRecentIncoming(address, text, dateSent) > 0) return

        val subscriptionId = subscriptionIdFrom(context, intent)
        val messageId = repo.insertIncoming(
            address = address,
            body = text,
            date = now,
            dateSent = dateSent,
            subscriptionId = subscriptionId
        )
        val threadId = when {
            messageId > 0 -> repo.messageById(messageId)?.threadId ?: -1L
            else -> repo.threadIdForAddress(address)
        }
        if (threadId > 0) {
            ConversationMeta.noteThreadAddress(context, threadId, address)
        }
        SmsEvents.emit(
            SmsEvents.Change(
                SmsEvents.Kind.INCOMING,
                threadId = threadId,
                messageId = messageId,
                address = address
            )
        )
        // Notify even if the provider insert was refused (messageId -1):
        // the user must still learn a text arrived; the tap opens the
        // conversation by address/thread as far as it exists.
        SmsBubbles.notifyIncoming(
            context, address, text, now,
            threadId = threadId,
            messageId = messageId,
            subscriptionId = subscriptionId
        )
    }

    /**
     * Which subscription received this text, or -1 when Android does not
     * say. There is no single documented extra: AOSP puts the subId under
     * [SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX] (despite the name),
     * older/OEM builds use "subscription" / "phone_id" / "slot_id" /
     * "sim_id", sometimes carrying a slot index instead of a subId. A
     * candidate that matches an active subscription is taken as a subId; a
     * small candidate is treated as a slot and mapped through
     * SubscriptionManager. Anything unverifiable stays -1 (unavailable) —
     * the SIM is never guessed.
     */
    private fun subscriptionIdFrom(context: Context, intent: Intent): Int {
        // Keys that carry a subscription id vs keys that carry a slot
        // index. Ambiguous OEM keys ("subscription", "sim_id") are only
        // trusted on an exact active-subscription match below, never
        // reinterpreted as a slot — that could blame the wrong SIM.
        val subIdKeys = listOf(
            SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
            "android.telephony.extra.SUBSCRIPTION_ID",
            "subscription",
            "sim_id"
        )
        val slotKeys = listOf(
            SubscriptionManager.EXTRA_SLOT_INDEX,
            "slot_id",
            "phone_id"
        )
        fun extra(key: String): Int? = try {
            if (intent.hasExtra(key)) {
                intent.getIntExtra(key, -1).takeIf { it >= 0 }
            } else {
                null
            }
        } catch (t: Throwable) {
            null
        }
        val subCandidates = subIdKeys.mapNotNull { extra(it) }
        val slotCandidates = slotKeys.mapNotNull { extra(it) }
        if (subCandidates.isEmpty() && slotCandidates.isEmpty()) return -1

        val manager = try {
            context.getSystemService(SubscriptionManager::class.java)
        } catch (t: Throwable) {
            null
        }
        val active = try {
            manager?.activeSubscriptionInfoList.orEmpty()
        } catch (t: Throwable) {
            emptyList()
        }
        // Exact subId match wins.
        for (candidate in subCandidates) {
            if (active.any { it.subscriptionId == candidate }) return candidate
        }
        // Slot-carrying keys map through SubscriptionManager.
        for (candidate in slotCandidates) {
            if (candidate > 3) continue
            val bySlot = active.firstOrNull { it.simSlotIndex == candidate }
            if (bySlot != null) return bySlot.subscriptionId
            val ids = try {
                @Suppress("DEPRECATION")
                manager?.getSubscriptionIds(candidate)
            } catch (t: Throwable) {
                null
            }
            val mapped = ids?.firstOrNull { it >= 0 }
            if (mapped != null) return mapped
        }
        // No active list to verify against (permission): a lone candidate
        // from the AOSP key is the subId AOSP put there; anything else is
        // unverifiable and stays unknown.
        val aosp = try {
            if (intent.hasExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX)) {
                intent.getIntExtra(
                    SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, -1
                )
            } else {
                -1
            }
        } catch (t: Throwable) {
            -1
        }
        return if (aosp > 3) aosp else -1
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
