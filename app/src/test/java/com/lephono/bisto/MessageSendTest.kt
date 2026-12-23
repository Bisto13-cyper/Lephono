package com.lephono.bisto

import com.lephono.bisto.core.LoadGeneration
import com.lephono.bisto.core.MessageSend
import com.lephono.bisto.core.PendingMessage
import com.lephono.bisto.core.ProviderMessage
import com.lephono.bisto.core.SendFailure
import com.lephono.bisto.core.SendState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageSendTest {

    private fun pending(
        clientId: String = "c1",
        body: String = "hello",
        date: Long = 1_000L,
        state: SendState = SendState.SENDING,
        providerId: Long = -1L,
        attempt: Int = 1,
        partsTotal: Int = 1,
        partsOk: Int = 0
    ) = PendingMessage(
        clientId = clientId,
        threadId = 7L,
        address = "+201012345678",
        body = body,
        date = date,
        state = state,
        providerId = providerId,
        attempt = attempt,
        partsTotal = partsTotal,
        partsOk = partsOk
    )

    @Test
    fun resultCodesMapToFriendlyFailures() {
        assertNull(MessageSend.failureForResultCode(-1)) // RESULT_OK
        assertEquals(SendFailure.NO_SERVICE, MessageSend.failureForResultCode(4))
        assertEquals(SendFailure.RADIO_OFF, MessageSend.failureForResultCode(2))
        assertEquals(SendFailure.LIMIT_EXCEEDED, MessageSend.failureForResultCode(5))
        assertEquals(
            SendFailure.INVALID_DESTINATION,
            MessageSend.failureForResultCode(11)
        )
        assertEquals(SendFailure.PERMISSION, MessageSend.failureForResultCode(20))
        assertEquals(SendFailure.GENERIC, MessageSend.failureForResultCode(1))
        assertEquals(SendFailure.GENERIC, MessageSend.failureForResultCode(999))
    }

    @Test
    fun singlePartOkBecomesSentAndErrorBecomesFailed() {
        val sent = MessageSend.applyPartResult(pending(), attempt = 1, resultCode = -1)
        assertEquals(SendState.SENT, sent.state)
        assertNull(sent.failure)

        val failed = MessageSend.applyPartResult(pending(), attempt = 1, resultCode = 4)
        assertEquals(SendState.FAILED, failed.state)
        assertEquals(SendFailure.NO_SERVICE, failed.failure)
    }

    @Test
    fun multipartNeedsEveryPartAndFirstFailureFailsAll() {
        var record = pending(partsTotal = 3)
        record = MessageSend.applyPartResult(record, 1, -1)
        assertEquals(SendState.SENDING, record.state)
        assertEquals(1, record.partsOk)
        record = MessageSend.applyPartResult(record, 1, -1)
        assertEquals(SendState.SENDING, record.state)
        record = MessageSend.applyPartResult(record, 1, -1)
        assertEquals(SendState.SENT, record.state)

        var failing = pending(partsTotal = 2)
        failing = MessageSend.applyPartResult(failing, 1, -1)
        failing = MessageSend.applyPartResult(failing, 1, 2)
        assertEquals(SendState.FAILED, failing.state)
        assertEquals(SendFailure.RADIO_OFF, failing.failure)
    }

    @Test
    fun staleAttemptAndTerminalResultsAreIgnored() {
        val retried = MessageSend.retry(
            pending(state = SendState.FAILED), now = 2_000L
        )
        assertEquals(2, retried.attempt)
        assertEquals(SendState.SENDING, retried.state)
        // Late failure from attempt 1 must not fail the retry.
        val afterStale = MessageSend.applyPartResult(retried, attempt = 1, resultCode = 1)
        assertEquals(SendState.SENDING, afterStale.state)
        // Late success from attempt 1 must not mark the retry sent either.
        assertEquals(
            SendState.SENDING,
            MessageSend.applyPartResult(retried, attempt = 1, resultCode = -1).state
        )
        // Terminal states never flip.
        val sent = pending(state = SendState.SENT)
        assertEquals(
            SendState.SENT,
            MessageSend.applyPartResult(sent, attempt = 1, resultCode = 1).state
        )
        val failed = pending(state = SendState.FAILED)
        assertEquals(
            SendState.FAILED,
            MessageSend.applyPartResult(failed, attempt = 1, resultCode = -1).state
        )
    }

    @Test
    fun retryOnlyFromFailed() {
        assertEquals(
            SendState.SENDING,
            MessageSend.retry(pending(state = SendState.SENDING), 5L).state
        )
        val sent = pending(state = SendState.SENT)
        assertEquals(sent, MessageSend.retry(sent, 5L))
    }

    @Test
    fun draftClearsOnlyAfterAcceptedSend() {
        assertTrue(MessageSend.shouldClearDraft(sendAccepted = true))
        assertFalse(MessageSend.shouldClearDraft(sendAccepted = false))
    }

    @Test
    fun draftKeyIsPerConversation() {
        assertEquals("t:7", MessageSend.draftKey(7L, "+201012345678"))
        assertEquals(
            MessageSend.draftKey(-1L, "01012345678"),
            MessageSend.draftKey(-1L, "+20 101 234 5678")
        )
        assertFalse(
            MessageSend.draftKey(-1L, "01012345678") ==
                MessageSend.draftKey(-1L, "01099999999")
        )
    }

    @Test
    fun providerRowSuppressesLocalDuplicateById() {
        val provider = listOf(ProviderMessage(42L, "hello", 1_000L, 2))
        val local = listOf(pending(providerId = 42L, state = SendState.SENT))
        assertTrue(MessageSend.unmatchedPending(provider, local).isEmpty())
    }

    @Test
    fun providerMatchIsOneToOneSoRepeatedTextKeepsBothBubbles() {
        val provider = listOf(ProviderMessage(42L, "ok", 1_000L, 2))
        val local = listOf(
            pending(clientId = "a", body = "ok", date = 1_000L),
            pending(clientId = "b", body = "ok", date = 1_500L)
        )
        val unmatched = MessageSend.unmatchedPending(provider, local)
        assertEquals(1, unmatched.size)
        assertEquals("b", unmatched[0].clientId)
    }

    @Test
    fun unmatchedKeepsFailedAndDedupesClientId() {
        val local = listOf(
            pending(clientId = "a", state = SendState.FAILED),
            pending(clientId = "a", state = SendState.FAILED)
        )
        assertEquals(1, MessageSend.unmatchedPending(emptyList(), local).size)
        // Incoming provider rows never swallow an outgoing record.
        val incoming = listOf(ProviderMessage(1L, "hello", 1_000L, 1))
        assertEquals(1, MessageSend.unmatchedPending(incoming, local).size)
        // Same body long ago is a different message.
        val old = listOf(ProviderMessage(2L, "hello", 1_000L, 2))
        val recent = listOf(pending(date = 1_000L + 60 * 60 * 1000L))
        assertEquals(1, MessageSend.unmatchedPending(old, recent).size)
    }

    @Test
    fun providerTypesMapToStatesWithoutDelivered() {
        assertEquals(SendState.SENT, MessageSend.stateForProviderType(2))
        assertEquals(SendState.SENDING, MessageSend.stateForProviderType(4))
        assertEquals(SendState.SENDING, MessageSend.stateForProviderType(6))
        assertEquals(SendState.FAILED, MessageSend.stateForProviderType(5))
        assertNull(MessageSend.stateForProviderType(1))
        assertTrue(MessageSend.isMineType(5))
        assertFalse(MessageSend.isMineType(1))
    }

    @Test
    fun staleSendingSettlesToFailedButFreshSendingStays() {
        val old = pending(date = 0L)
        val settled = MessageSend.settleStale(old, now = 11 * 60 * 1000L)
        assertEquals(SendState.FAILED, settled.state)
        assertEquals(SendFailure.GENERIC, settled.failure)
        val fresh = pending(date = 10 * 60 * 1000L)
        assertEquals(
            SendState.SENDING,
            MessageSend.settleStale(fresh, now = 11 * 60 * 1000L).state
        )
    }

    @Test
    fun loadGenerationOnlyNewestApplies() {
        val generation = LoadGeneration()
        val first = generation.next()
        val second = generation.next()
        assertFalse(generation.isCurrent(first))
        assertTrue(generation.isCurrent(second))
    }
}
