package com.lephono.bisto.core

/**
 * Pure send-state logic for outgoing SMS (1.9.18). No Android imports so the
 * state machine, dedupe and stale-result guards are unit-testable; the
 * platform layer (SmsSender / SmsStatusReceiver) only translates between
 * SmsManager result codes, the Telephony provider and these types.
 *
 * "Sent" means the radio accepted the message (sentIntent RESULT_OK).
 * "Delivered" is separate and stricter: it is set only when a delivery
 * report requested via SmsManager's deliveryIntent comes back RESULT_OK
 * for every part (see [MessageSend.applyDeliveryResult]); a message whose
 * carrier never reports stays Sent forever, which is the honest answer.
 */
enum class SendState { SENDING, SENT, FAILED }

/** Friendly failure buckets mapped from SmsManager sentIntent result codes. */
enum class SendFailure {
    GENERIC, NO_SERVICE, RADIO_OFF, LIMIT_EXCEEDED, INVALID_DESTINATION, PERMISSION
}

/**
 * One outgoing message Lephono is tracking locally. [clientId] is generated
 * before sending and is the identity used for dedupe and for matching the
 * asynchronous sentIntent result; [providerId] is the Telephony row id, or
 * -1 when the provider refused the write (Lephono is not the default SMS
 * app) — the local record is then the only thing keeping the bubble visible.
 * [attempt] is bumped on every retry so a late result from an earlier
 * attempt can be recognised as stale and ignored.
 */
data class PendingMessage(
    val clientId: String,
    val threadId: Long,
    val address: String,
    val body: String,
    val date: Long,
    val state: SendState = SendState.SENDING,
    val failure: SendFailure? = null,
    val providerId: Long = -1L,
    val attempt: Int = 1,
    val partsTotal: Int = 1,
    val partsOk: Int = 0,
    /**
     * Subscription the message was sent from (explicit SIM choice, the
     * Settings default SMS SIM, or the system default SMS subscription when
     * Android names one). -1 = unknown; the UI must say so, not guess.
     */
    val subscriptionId: Int = -1,
    /** Parts whose delivery report came back RESULT_OK. */
    val partsDelivered: Int = 0,
    /** When the last part's delivery report confirmed receipt; 0 = never. */
    val deliveredAt: Long = 0L
) {
    /** Delivered only on a confirmed delivery report, never from Sent. */
    val delivered: Boolean get() = deliveredAt > 0L
}

/** Minimal provider-row shape the merge logic needs (mirrors SmsMessage). */
data class ProviderMessage(
    val id: Long,
    val body: String,
    val date: Long,
    val type: Int
)

object MessageSend {

    // Telephony.Sms.MESSAGE_TYPE_* values, duplicated to stay Android-free.
    const val TYPE_INBOX = 1
    const val TYPE_SENT = 2
    const val TYPE_DRAFT = 3
    const val TYPE_OUTBOX = 4
    const val TYPE_FAILED = 5
    const val TYPE_QUEUED = 6

    // Activity.RESULT_OK and SmsManager.RESULT_ERROR_* / RESULT_* values.
    const val RESULT_OK = -1
    private const val RESULT_ERROR_GENERIC_FAILURE = 1
    private const val RESULT_ERROR_RADIO_OFF = 2
    private const val RESULT_ERROR_NULL_PDU = 3
    private const val RESULT_ERROR_NO_SERVICE = 4
    private const val RESULT_ERROR_LIMIT_EXCEEDED = 5
    private const val RESULT_ERROR_FDN_CHECK_FAILURE = 6
    private const val RESULT_ERROR_SHORT_CODE_NOT_ALLOWED = 7
    private const val RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED = 8
    private const val RESULT_RADIO_NOT_AVAILABLE = 9
    private const val RESULT_NETWORK_REJECT = 10
    private const val RESULT_INVALID_ARGUMENTS = 11
    private const val RESULT_INVALID_STATE = 12
    private const val RESULT_NO_MEMORY = 13
    private const val RESULT_INVALID_SMSC_ADDRESS = 14
    private const val RESULT_OPERATION_NOT_ALLOWED = 15
    private const val RESULT_INTERNAL_ERROR = 16
    private const val RESULT_NO_RESOURCES = 17
    private const val RESULT_CANCELLED = 18
    private const val RESULT_REQUEST_NOT_SUPPORTED = 19
    private const val RESULT_NO_DEFAULT_SMS_APP = 20
    private const val RESULT_RIL_RADIO_NOT_AVAILABLE = 21
    private const val RESULT_RIL_SMS_SEND_FAIL_RETRY = 22
    private const val RESULT_RIL_NETWORK_REJECT = 23
    private const val RESULT_RIL_INVALID_STATE = 24
    private const val RESULT_RIL_INVALID_ARGUMENTS = 25
    private const val RESULT_RIL_NO_MEMORY = 26
    private const val RESULT_RIL_REQUEST_RATE_LIMITED = 27
    private const val RESULT_RIL_INVALID_SMSC_ADDRESS = 28
    private const val RESULT_RIL_MODEM_ERR = 29
    private const val RESULT_RIL_NETWORK_ERR = 30
    private const val RESULT_RIL_ENCODING_ERR = 31
    private const val RESULT_RIL_INVALID_SMS_FORMAT = 32
    private const val RESULT_RIL_SYSTEM_ERR = 33
    private const val RESULT_RIL_REQUEST_NOT_SUPPORTED = 34
    private const val RESULT_RIL_NO_SUBSCRIPTION = 35
    private const val RESULT_RIL_SIM_ERR = 36
    private const val RESULT_RIL_INVALID_SIM_STATE = 37
    private const val RESULT_RIL_SIM_ABSENT = 38

    /** Null means the part was accepted (RESULT_OK); anything else failed. */
    fun failureForResultCode(resultCode: Int): SendFailure? = when (resultCode) {
        RESULT_OK -> null
        RESULT_ERROR_NO_SERVICE, RESULT_NETWORK_REJECT,
        RESULT_RIL_NETWORK_REJECT, RESULT_RIL_NETWORK_ERR,
        RESULT_RIL_NO_SUBSCRIPTION, RESULT_RIL_SIM_ABSENT,
        RESULT_RIL_INVALID_SIM_STATE, RESULT_RIL_SIM_ERR -> SendFailure.NO_SERVICE
        RESULT_ERROR_RADIO_OFF, RESULT_RADIO_NOT_AVAILABLE,
        RESULT_RIL_RADIO_NOT_AVAILABLE -> SendFailure.RADIO_OFF
        RESULT_ERROR_LIMIT_EXCEEDED, RESULT_RIL_REQUEST_RATE_LIMITED ->
            SendFailure.LIMIT_EXCEEDED
        RESULT_INVALID_ARGUMENTS, RESULT_ERROR_NULL_PDU,
        RESULT_INVALID_SMSC_ADDRESS, RESULT_RIL_INVALID_SMSC_ADDRESS,
        RESULT_RIL_INVALID_ARGUMENTS, RESULT_RIL_INVALID_SMS_FORMAT,
        RESULT_ERROR_FDN_CHECK_FAILURE, RESULT_ERROR_SHORT_CODE_NOT_ALLOWED,
        RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED ->
            SendFailure.INVALID_DESTINATION
        RESULT_OPERATION_NOT_ALLOWED, RESULT_NO_DEFAULT_SMS_APP ->
            SendFailure.PERMISSION
        // GENERIC_FAILURE and every other/unknown code: honest generic.
        else -> SendFailure.GENERIC
    }

    /** Send state implied by a provider row type, or null for incoming rows. */
    fun stateForProviderType(type: Int): SendState? = when (type) {
        TYPE_SENT -> SendState.SENT
        TYPE_OUTBOX, TYPE_QUEUED -> SendState.SENDING
        TYPE_FAILED -> SendState.FAILED
        else -> null
    }

    fun isMineType(type: Int): Boolean = stateForProviderType(type) != null

    /**
     * Apply one part's sentIntent result. Stale results (an [attempt] that
     * is not the record's current attempt — e.g. a late callback from before
     * a retry) and results arriving after a terminal state are ignored, so
     * a refresh/retry race can never flip Sent back to Failed or resurrect
     * a failed bubble. Multipart: Sent only when every part reported OK;
     * the first failed part fails the whole message.
     */
    fun applyPartResult(
        current: PendingMessage,
        attempt: Int,
        resultCode: Int
    ): PendingMessage {
        if (attempt != current.attempt) return current
        if (current.state != SendState.SENDING) return current
        val failure = failureForResultCode(resultCode)
        if (failure != null) {
            return current.copy(state = SendState.FAILED, failure = failure)
        }
        val ok = current.partsOk + 1
        return if (ok >= current.partsTotal.coerceAtLeast(1)) {
            current.copy(state = SendState.SENT, failure = null, partsOk = ok)
        } else {
            current.copy(partsOk = ok)
        }
    }

    /** Retry is only meaningful from Failed; it starts a fresh attempt. */
    fun retry(current: PendingMessage, now: Long): PendingMessage =
        if (current.state != SendState.FAILED) current
        else current.copy(
            state = SendState.SENDING,
            failure = null,
            attempt = current.attempt + 1,
            partsOk = 0,
            partsDelivered = 0,
            deliveredAt = 0L,
            date = now
        )

    /**
     * Apply one part's delivery-report result. Only RESULT_OK counts, only
     * for the current attempt, and only once the message is Sent (a report
     * for a failed/stale attempt proves nothing). Delivered is stamped when
     * every part has reported; a non-OK report leaves the message Sent —
     * "not confirmed" is not the same claim as "failed".
     */
    fun applyDeliveryResult(
        current: PendingMessage,
        attempt: Int,
        resultCode: Int,
        now: Long
    ): PendingMessage {
        if (attempt != current.attempt) return current
        if (current.state != SendState.SENT) return current
        if (current.delivered) return current
        if (resultCode != RESULT_OK) return current
        val delivered = current.partsDelivered + 1
        return if (delivered >= current.partsTotal.coerceAtLeast(1)) {
            current.copy(partsDelivered = delivered, deliveredAt = now)
        } else {
            current.copy(partsDelivered = delivered)
        }
    }

    /**
     * The draft is cleared only once the send was accepted (handed to
     * SmsManager without a synchronous refusal). A refused send keeps the
     * typed text exactly as it was; an asynchronous failure later is
     * recovered from the failed bubble (Retry / Edit), not by silently
     * rewriting whatever the user has typed since.
     */
    fun shouldClearDraft(sendAccepted: Boolean): Boolean = sendAccepted

    /**
     * Stable per-conversation draft key. Thread id wins when known; the
     * normalised address is the fallback so a draft survives even before a
     * provider thread exists, and two conversations never share a draft.
     */
    fun draftKey(threadId: Long, address: String): String =
        if (threadId > 0) "t:$threadId"
        else "a:" + Phones.normalize(address).ifEmpty { address.trim() }

    /**
     * Which local records still need their own bubble next to the provider
     * rows. A record is dropped when the provider already shows it: same
     * provider id, or (when the provider write was refused / the id is
     * unknown) a one-to-one match on an outgoing row with the same body
     * within [matchWindowMs]. One-to-one matters: sending "ok" twice must
     * keep both bubbles. Duplicate clientIds collapse to the first record.
     */
    fun unmatchedPending(
        provider: List<ProviderMessage>,
        pending: List<PendingMessage>,
        matchWindowMs: Long = 5 * 60 * 1000L
    ): List<PendingMessage> {
        val providerIds = provider.mapTo(HashSet()) { it.id }
        val claimed = HashSet<Long>()
        val seenClients = HashSet<String>()
        val out = ArrayList<PendingMessage>()
        for (record in pending) {
            if (!seenClients.add(record.clientId)) continue
            if (record.providerId > 0 && record.providerId in providerIds) continue
            val match = provider.firstOrNull { row ->
                row.id !in claimed &&
                    isMineType(row.type) &&
                    row.body == record.body &&
                    kotlin.math.abs(row.date - record.date) <= matchWindowMs
            }
            if (match != null) {
                claimed.add(match.id)
                continue
            }
            out.add(record)
        }
        return out
    }

    /**
     * A SENDING record whose result never arrived (process death, radio
     * never answered) must not spin forever across restarts: after
     * [staleAfterMs] it is shown as Failed (generic) so Retry/Edit appear.
     * Only applied when re-reading persisted records, never mid-send.
     */
    fun settleStale(
        record: PendingMessage,
        now: Long,
        staleAfterMs: Long = 10 * 60 * 1000L
    ): PendingMessage =
        if (record.state == SendState.SENDING && now - record.date > staleAfterMs) {
            record.copy(state = SendState.FAILED, failure = SendFailure.GENERIC)
        } else record
}

/**
 * Monotonic generation guard for async thread loads: every refresh takes
 * the next generation, and only the newest result may be applied, so a
 * slow stale query can never overwrite a fresher thread (the classic
 * "sent message disappeared" race).
 */
class LoadGeneration {
    private var current = 0

    @Synchronized
    fun next(): Int = ++current

    @Synchronized
    fun isCurrent(generation: Int): Boolean = generation == current
}

/**
 * Stable keys for per-message metadata (star/pin) in MessageMetaStore. A
 * provider row id is stable for the life of the row, so it wins; a local
 * outgoing record that never reached the provider is keyed by its clientId.
 * The two namespaces can never collide.
 */
object MessageKeys {
    fun forProvider(providerId: Long): String = "p:$providerId"
    fun forClient(clientId: String): String = "c:$clientId"

    /** Provider id wins when known; null when neither identity exists. */
    fun of(providerId: Long, clientId: String?): String? = when {
        providerId > 0 -> forProvider(providerId)
        !clientId.isNullOrBlank() -> forClient(clientId)
        else -> null
    }

    fun providerIdOf(key: String): Long? =
        if (key.startsWith("p:")) key.drop(2).toLongOrNull() else null
}

/**
 * How much of an incoming message a notification may show (MessageMetaStore
 * pref `notif_privacy`). FULL shows sender + body everywhere including the
 * lock screen; SENDER_ONLY names the sender but never the body (lock screen
 * included); HIDDEN shows neither — a generic "new message" only, and
 * nothing at all on the lock screen.
 */
enum class NotificationPrivacy {
    FULL, SENDER_ONLY, HIDDEN;

    companion object {
        fun fromName(name: String?): NotificationPrivacy =
            entries.firstOrNull { it.name == name } ?: FULL
    }
}

/** What a notification may display, resolved from [NotificationPrivacy]. */
data class NotificationContent(
    val title: String,
    val body: String,
    /** NotificationCompat.VISIBILITY_* value: PUBLIC 1, PRIVATE 0, SECRET -1. */
    val visibility: Int,
    /** Lock-screen (public version) title/body; null = same as [title]/[body]. */
    val publicTitle: String?,
    val publicBody: String?
)

object NotificationPrivacyLogic {
    const val VISIBILITY_SECRET = -1
    const val VISIBILITY_PRIVATE = 0
    const val VISIBILITY_PUBLIC = 1

    /**
     * [genericTitle]/[genericBody] are the localised "app name" / "New
     * message" strings supplied by the platform layer; this stays pure.
     */
    fun resolve(
        privacy: NotificationPrivacy,
        sender: String,
        body: String,
        genericTitle: String,
        genericBody: String
    ): NotificationContent = when (privacy) {
        NotificationPrivacy.FULL -> NotificationContent(
            title = sender, body = body,
            visibility = VISIBILITY_PUBLIC,
            publicTitle = null, publicBody = null
        )
        NotificationPrivacy.SENDER_ONLY -> NotificationContent(
            title = sender, body = genericBody,
            visibility = VISIBILITY_PRIVATE,
            publicTitle = sender, publicBody = genericBody
        )
        NotificationPrivacy.HIDDEN -> NotificationContent(
            title = genericTitle, body = genericBody,
            visibility = VISIBILITY_SECRET,
            publicTitle = genericTitle, publicBody = genericBody
        )
    }
}

/**
 * Pure message-content classifiers behind SmsRepo's OTP / link search
 * scopes. Deliberately conservative: an OTP hit needs a 4-8 digit code
 * near a code-ish word (or a standalone code), so ordinary numbers in a
 * chat ("meet at 12345 street") do not flood the OTP filter.
 */
object MessageSearch {
    private val CODE_WORDS = listOf(
        "code", "otp", "pin", "password", "passcode", "verification",
        "verify", "رمز", "كود", "تحقق", "Bestätigungscode", "Code"
    )
    private val DIGIT_RUN = Regex("""(?<!\d)(\d{4,8})(?!\d)""")
    private val LINK = Regex(
        """(?i)\b(?:https?://|www\.)[^\s<>"']+|\b[a-z0-9-]+(?:\.[a-z0-9-]+)+/(?:[^\s<>"']*)"""
    )

    /** The one-time code in [body], or null when it carries none. */
    fun otpCode(body: String): String? {
        val runs = DIGIT_RUN.findAll(body).map { it.value }.toList()
        if (runs.isEmpty()) return null
        val lower = body.lowercase()
        val hasCodeWord = CODE_WORDS.any { lower.contains(it.lowercase()) }
        // A bare short message that is just the code also counts.
        val bareCode = body.trim().let { it in runs }
        return if (hasCodeWord || bareCode) runs.first() else null
    }

    fun hasOtp(body: String): Boolean = otpCode(body) != null

    fun links(body: String): List<String> =
        LINK.findAll(body).map { it.value.trimEnd('.', ',', ')', ']', '!', '?') }
            .filter { it.isNotEmpty() }.toList()

    fun hasLink(body: String): Boolean = LINK.containsMatchIn(body)

    /**
     * Number search that ignores formatting: the query's digits must appear
     * in the address's digits (so "0100 123" finds "+20100123…"), falling
     * back to a plain case-insensitive substring for alphanumeric senders.
     */
    fun numberMatches(address: String, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        val qDigits = Phones.digits(q)
        if (qDigits.length >= 3) {
            val addressDigits = Phones.digits(address)
            // Trunk-0 and country-code spellings of the same number must
            // match each other ("0100 123…" finds "+20100123…" and back).
            val variants = setOf(
                qDigits,
                qDigits.removePrefix("0"),
                Phones.digits(Phones.normalize(q))
            ).filter { it.length >= 3 }
            return variants.any { addressDigits.contains(it) } ||
                Phones.digits(Phones.normalize(address)).let { normalized ->
                    variants.any { normalized.contains(it) }
                }
        }
        return address.contains(q, ignoreCase = true)
    }
}

/** One user-saved piece of text (a kept message body or a reusable snippet). */
data class SavedText(
    val id: Long,
    val text: String,
    val createdAt: Long,
    /** [MessageKeys] key of the source message, when saved from one. */
    val sourceKey: String? = null
)

/** Tab-separated %-escaped codec for [SavedText], same pattern as drafts. */
object SavedTextCodec {
    private fun esc(s: String): String = s
        .replace("%", "%25").replace("\t", "%09")
        .replace("\n", "%0A").replace("\r", "%0D")

    private fun unesc(s: String): String = s
        .replace("%09", "\t").replace("%0A", "\n")
        .replace("%0D", "\r").replace("%25", "%")

    fun encode(entry: SavedText): String = listOf(
        entry.id.toString(),
        entry.createdAt.toString(),
        esc(entry.sourceKey ?: ""),
        esc(entry.text)
    ).joinToString("\t")

    fun decode(line: String): SavedText? {
        val p = line.split("\t")
        if (p.size < 4) return null
        return SavedText(
            id = p[0].toLongOrNull() ?: return null,
            createdAt = p[1].toLongOrNull() ?: return null,
            sourceKey = unesc(p[2]).ifEmpty { null },
            text = unesc(p[3])
        )
    }
}
