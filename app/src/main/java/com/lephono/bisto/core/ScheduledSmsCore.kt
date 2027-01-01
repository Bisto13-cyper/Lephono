package com.lephono.bisto.core

/**
 * Pure logic for scheduled SMS (#19, 1.9.28).
 *
 * A scheduled message is persisted before its alarm is armed and is
 * claimed (PENDING -> SENDING, persisted) before it is handed to
 * SmsSender, so a duplicate alarm, a reboot re-arm racing the alarm,
 * or process death can never send it twice. The terminal states stay
 * listed until the user deletes them: SENT means SmsManager accepted
 * it (the usual Sent/Delivered tracking then lives on the message
 * itself), FAILED means it was refused — honestly, with the option
 * to edit and schedule again or send now. Nothing is silently dropped.
 *
 * SIM choice mirrors SmsSender.sendTracked's subscriptionId contract:
 * [SIM_DEFAULT_SETTING] (-2) = whatever Settings' default SMS SIM is
 * at send time, [SIM_SYSTEM] (-1) = force the system default SMS
 * subscription, >= 0 = exactly that SIM (fails honestly if it is gone
 * by then, never silently leaves from the other SIM).
 */
object ScheduledSmsCore {

    const val SIM_DEFAULT_SETTING = -2
    const val SIM_SYSTEM = -1

    enum class State(val stored: String) {
        PENDING("pending"),
        SENDING("sending"),
        SENT("sent"),
        FAILED("failed"),
        CANCELLED("cancelled");

        companion object {
            fun fromStored(value: String?): State =
                entries.firstOrNull { it.stored == value } ?: PENDING
        }
    }

    data class ScheduledSms(
        val id: String,
        val threadId: Long = -1L,
        val address: String,
        /** Display snapshot (contact name) for the list; "" = number only. */
        val displayName: String = "",
        val body: String,
        val triggerAt: Long,
        val createdAt: Long,
        val subscriptionId: Int = SIM_DEFAULT_SETTING,
        val state: State = State.PENDING,
        /** When the send was attempted (SENT/FAILED), 0 while pending. */
        val attemptedAt: Long = 0L,
        /** SendFailure name when FAILED, "" otherwise. */
        val failure: String = ""
    )

    enum class Error { NO_ADDRESS, NO_BODY, TRIGGER_NOT_FUTURE }

    /** Empty = scheduleable. The editor disables Save while non-empty. */
    fun validate(
        address: String,
        body: String,
        triggerAt: Long,
        now: Long
    ): List<Error> {
        val errors = ArrayList<Error>()
        if (address.isBlank()) errors.add(Error.NO_ADDRESS)
        if (body.isBlank()) errors.add(Error.NO_BODY)
        if (triggerAt <= now) errors.add(Error.TRIGGER_NOT_FUTURE)
        return errors
    }

    /**
     * The subscriptionId argument for SmsSender.sendTracked: the
     * stored choice translated to its contract (null = Settings
     * default, -1 = system, >= 0 = exact SIM).
     */
    fun senderSubscriptionId(stored: Int): Int? =
        if (stored == SIM_DEFAULT_SETTING) null else stored

    /** PENDING first by trigger, then history newest-attempt first. */
    fun sorted(items: List<ScheduledSms>): List<ScheduledSms> =
        items.sortedWith(
            compareBy<ScheduledSms> {
                when (it.state) {
                    State.PENDING, State.SENDING -> 0
                    else -> 1
                }
            }.thenBy {
                if (it.state == State.PENDING || it.state == State.SENDING) {
                    it.triggerAt
                } else {
                    -maxOf(it.attemptedAt, it.triggerAt)
                }
            }
        )

    /**
     * Reconcile after reboot / list open: a SENDING claim older than
     * [staleSendingMillis] means the process died mid-send and the
     * outcome is genuinely unknown — mark it FAILED (never auto-resend:
     * the original may have gone out). Returns the changed items only.
     */
    fun staleSending(
        items: List<ScheduledSms>,
        now: Long,
        staleSendingMillis: Long = 15L * 60L * 1000L
    ): List<ScheduledSms> = items.filter {
        it.state == State.SENDING &&
            now - maxOf(it.attemptedAt, it.triggerAt) > staleSendingMillis
    }.map {
        it.copy(state = State.FAILED, failure = "UNKNOWN")
    }

    /** Pending items whose time has come (alarm, boot, list open). */
    fun due(items: List<ScheduledSms>, now: Long): List<ScheduledSms> =
        items.filter { it.state == State.PENDING && it.triggerAt <= now }
            .sortedBy { it.triggerAt }
}
