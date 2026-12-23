package com.lephono.bisto

import com.lephono.bisto.core.MessageKeys
import com.lephono.bisto.core.MessageSearch
import com.lephono.bisto.core.MessageSend
import com.lephono.bisto.core.NotificationPrivacy
import com.lephono.bisto.core.NotificationPrivacyLogic
import com.lephono.bisto.core.PendingMessage
import com.lephono.bisto.core.SavedText
import com.lephono.bisto.core.SavedTextCodec
import com.lephono.bisto.core.SendState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.9.19 pure logic: delivery reports, meta keys, privacy, search, saved. */
class MessageMetaTest {

    private fun sent(parts: Int = 1) = PendingMessage(
        clientId = "c1", threadId = 7L, address = "0100", body = "hi",
        date = 1_000L, state = SendState.SENT, partsTotal = parts,
        partsOk = parts, attempt = 2
    )

    @Test
    fun deliveredOnlyOnConfirmedReport() {
        val delivered = MessageSend.applyDeliveryResult(
            sent(), attempt = 2, resultCode = MessageSend.RESULT_OK, now = 5_000L
        )
        assertTrue(delivered.delivered)
        assertEquals(5_000L, delivered.deliveredAt)
        // A non-OK report never stamps Delivered; the message stays Sent.
        val unconfirmed = MessageSend.applyDeliveryResult(
            sent(), attempt = 2, resultCode = 1, now = 5_000L
        )
        assertFalse(unconfirmed.delivered)
        assertEquals(SendState.SENT, unconfirmed.state)
    }

    @Test
    fun deliveryReportGuards() {
        // Stale attempt (from before a retry) proves nothing.
        assertFalse(
            MessageSend.applyDeliveryResult(sent(), 1, MessageSend.RESULT_OK, 5L)
                .delivered
        )
        // Not yet Sent: a report cannot deliver a failed/sending message.
        val failed = sent().copy(state = SendState.FAILED)
        assertFalse(
            MessageSend.applyDeliveryResult(failed, 2, MessageSend.RESULT_OK, 5L)
                .delivered
        )
        // Multipart: every part must report.
        val oneOfTwo = MessageSend.applyDeliveryResult(
            sent(parts = 2), 2, MessageSend.RESULT_OK, 5L
        )
        assertFalse(oneOfTwo.delivered)
        val both = MessageSend.applyDeliveryResult(
            oneOfTwo, 2, MessageSend.RESULT_OK, 6L
        )
        assertTrue(both.delivered)
        // Retry clears any delivery state.
        val retried = MessageSend.retry(
            sent().copy(state = SendState.FAILED, deliveredAt = 9L), 10L
        )
        assertFalse(retried.delivered)
        assertEquals(0, retried.partsDelivered)
    }

    @Test
    fun messageKeysAreStableAndNamespaced() {
        assertEquals("p:42", MessageKeys.of(42L, "abc"))
        assertEquals("c:abc", MessageKeys.of(-1L, "abc"))
        assertNull(MessageKeys.of(-1L, null))
        assertNull(MessageKeys.of(0L, ""))
        assertEquals(42L, MessageKeys.providerIdOf("p:42"))
        assertNull(MessageKeys.providerIdOf("c:42"))
    }

    @Test
    fun notificationPrivacyResolution() {
        val full = NotificationPrivacyLogic.resolve(
            NotificationPrivacy.FULL, "Layla", "see you at 7", "Lephono", "New message"
        )
        assertEquals("Layla", full.title)
        assertEquals("see you at 7", full.body)
        assertEquals(NotificationPrivacyLogic.VISIBILITY_PUBLIC, full.visibility)

        val senderOnly = NotificationPrivacyLogic.resolve(
            NotificationPrivacy.SENDER_ONLY, "Layla", "see you at 7",
            "Lephono", "New message"
        )
        assertEquals("Layla", senderOnly.title)
        assertEquals("New message", senderOnly.body)
        assertEquals(
            NotificationPrivacyLogic.VISIBILITY_PRIVATE, senderOnly.visibility
        )
        assertEquals("New message", senderOnly.publicBody)

        val hidden = NotificationPrivacyLogic.resolve(
            NotificationPrivacy.HIDDEN, "Layla", "see you at 7",
            "Lephono", "New message"
        )
        assertEquals("Lephono", hidden.title)
        assertEquals("New message", hidden.body)
        assertEquals(NotificationPrivacyLogic.VISIBILITY_SECRET, hidden.visibility)

        assertEquals(
            NotificationPrivacy.FULL, NotificationPrivacy.fromName("nonsense")
        )
        assertEquals(
            NotificationPrivacy.HIDDEN, NotificationPrivacy.fromName("HIDDEN")
        )
    }

    @Test
    fun otpDetection() {
        assertEquals("441122", MessageSearch.otpCode("Your code is 441122"))
        assertEquals("1234", MessageSearch.otpCode("1234"))
        assertEquals("998877", MessageSearch.otpCode("رمز التحقق 998877"))
        // Ordinary numbers without a code word are not OTPs.
        assertNull(MessageSearch.otpCode("meet at 12345 street at 7"))
        assertNull(MessageSearch.otpCode("call me"))
        assertTrue(MessageSearch.hasOtp("OTP: 555111 do not share"))
    }

    @Test
    fun linkDetection() {
        assertTrue(MessageSearch.hasLink("see https://example.com/a?b=1 now"))
        assertTrue(MessageSearch.hasLink("go to www.example.com/x"))
        assertEquals(
            listOf("https://example.com/a"),
            MessageSearch.links("link: https://example.com/a.")
        )
        assertFalse(MessageSearch.hasLink("no links here, just 3.5 kg"))
    }

    @Test
    fun numberMatchingIgnoresFormatting() {
        assertTrue(MessageSearch.numberMatches("+201001234567", "0100 123"))
        assertTrue(MessageSearch.numberMatches("01001234567", "+20 100"))
        assertTrue(MessageSearch.numberMatches("VodafoneEG", "vodafone"))
        assertFalse(MessageSearch.numberMatches("+201001234567", "9999"))
        assertTrue(MessageSearch.numberMatches("+201001234567", ""))
    }

    @Test
    fun savedTextCodecRoundTrips() {
        val entry = SavedText(
            id = 123L, text = "line one\nline\ttwo 100%", createdAt = 999L,
            sourceKey = "p:42"
        )
        assertEquals(entry, SavedTextCodec.decode(SavedTextCodec.encode(entry)))
        val noSource = entry.copy(sourceKey = null)
        assertEquals(
            noSource, SavedTextCodec.decode(SavedTextCodec.encode(noSource))
        )
        assertNull(SavedTextCodec.decode("garbage"))
    }
}
