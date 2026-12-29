package com.lephono.bisto.core

/**
 * 1.9.26 item 1.1: pure parsing/dedupe for notification & bubble taps.
 *
 * Root causes this replaces (in MainActivity.navFromIntent /
 * SmsBubbles.notifyIncoming):
 *  - the specific message id was accepted by notifyIncoming and then
 *    dropped (`@Suppress("UNUSED_PARAMETER")`), so no highlight/scroll
 *    target ever reached the thread;
 *  - a tap whose thread id was unknown (-1, e.g. the provider insert
 *    was refused) but whose address was known produced NO thread
 *    target at all, so the tap landed on Messages home;
 *  - nothing identified one tap, so activity recreation re-read the
 *    retained launch intent and replayed the navigation.
 *
 * A [Target] therefore carries the message id and a per-post [token].
 * The token identifies one notification post: MainActivity records the
 * handled token in saved state, so recreation cannot replay it, while
 * a genuinely new message (new token) still navigates. A repeated tap
 * on the same post while that conversation is already open is
 * [Decision.ALREADY_THERE], not a second navigation.
 */
object NotificationNav {

    data class Target(
        val tabKey: String?,
        /** -1 when unknown; [address] then identifies the conversation. */
        val threadId: Long,
        val threadTitle: String,
        val threadAddress: String,
        /** Message to scroll to/highlight, -1 when none is known. */
        val messageId: Long,
        /** Identifies one notification post; "" for widget/tab taps. */
        val token: String
    ) {
        val isThread: Boolean
            get() = threadId > 0 || threadAddress.isNotBlank()
    }

    enum class Decision { NAVIGATE, ALREADY_THERE, DUPLICATE }

    /**
     * Build a target from intent extras, or null when there is nothing
     * to navigate to. A thread target exists when EITHER the thread id
     * or the address is known — never degrade an address-only tap to
     * the Messages home tab.
     */
    fun parse(
        tabKey: String?,
        threadId: Long,
        threadTitle: String?,
        threadAddress: String?,
        messageId: Long,
        token: String?
    ): Target? {
        val address = threadAddress?.trim().orEmpty()
        val hasThread = threadId > 0 || address.isNotEmpty()
        val tab = tabKey?.trim()?.takeIf { it.isNotEmpty() }
        if (!hasThread && tab == null) return null
        return Target(
            tabKey = if (hasThread) "messages" else tab,
            threadId = if (threadId > 0) threadId else -1L,
            threadTitle = threadTitle?.trim().orEmpty()
                .ifBlank { address },
            threadAddress = address,
            messageId = if (messageId > 0) messageId else -1L,
            token = token?.trim().orEmpty()
        )
    }

    /** Stable token for one notification post (same post, same token). */
    fun tokenFor(threadId: Long, address: String, messageId: Long, date: Long): String =
        "sms:" + (if (threadId > 0) threadId.toString() else address.trim()) +
            ":" + messageId + ":" + date

    /**
     * Should [target] navigate now?
     *  - [handledToken] is the token already consumed by this activity
     *    instance (restored across recreation): the same token again
     *    is a replay, [Decision.DUPLICATE].
     *  - Already viewing that conversation (same thread id, or same
     *    address tail when the id is unknown) with the same highlight:
     *    [Decision.ALREADY_THERE] — consume, do not re-navigate.
     *  - Otherwise [Decision.NAVIGATE], including a new message in the
     *    conversation already open (different highlight/token).
     */
    fun decide(
        target: Target,
        handledToken: String,
        currentThreadId: Long,
        currentThreadAddress: String,
        currentHighlight: Long
    ): Decision {
        if (target.token.isNotEmpty() && target.token == handledToken) {
            return Decision.DUPLICATE
        }
        if (target.isThread && currentThreadAddress.isNotBlank()) {
            val sameThread = when {
                target.threadId > 0 && currentThreadId > 0 ->
                    target.threadId == currentThreadId
                else -> {
                    val a = Phones.tail(Phones.normalize(target.threadAddress))
                    val b = Phones.tail(Phones.normalize(currentThreadAddress))
                    a.isNotEmpty() && a == b
                }
            }
            if (sameThread && target.messageId == currentHighlight) {
                return Decision.ALREADY_THERE
            }
        }
        return Decision.NAVIGATE
    }
}
