package com.lephono.bisto

import com.lephono.bisto.core.LoadGeneration
import com.lephono.bisto.core.MessageSend
import com.lephono.bisto.core.PendingMessage
import com.lephono.bisto.core.ProviderMessage
import com.lephono.bisto.core.SendState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** High-volume logic stress for 1.9.19 QA (no device, no user data). */
class QaStress1919Test {
    @Test fun sendStateMachineStress() {
        var sent = 0; var failed = 0
        repeat(20_000) { i ->
            val p = PendingMessage("c$i", 7L, "+100", "ok", i.toLong(),
                SendState.SENDING, null, -1L, 1, 3, 0)
            var cur = p
            // duplicate + stale callbacks interleaved
            cur = MessageSend.applyPartResult(cur, 1, -1)
            cur = MessageSend.applyPartResult(cur, 99, 4) // stale attempt ignored
            cur = MessageSend.applyPartResult(cur, 1, if (i % 2 == 0) -1 else 4)
            cur = MessageSend.applyPartResult(cur, 1, -1)
            if (cur.state == SendState.SENT) sent++ else if (cur.state == SendState.FAILED) failed++
        }
        assertEquals(10_000, sent); assertEquals(10_000, failed)
    }
    @Test fun dedupeStress() {
        val pending = (0 until 2_000).map {
            PendingMessage("c$it", 7L, "+100", "ok", it.toLong(), SendState.SENT, null, it.toLong()+1, 1, 1, 1)
        }
        val provider = (0 until 2_000).map { ProviderMessage(it.toLong()+1, "ok", it.toLong(), 2) }
        repeat(20) { assertTrue(MessageSend.unmatchedPending(provider, pending).isEmpty()) }
    }
    @Test fun generationStress() {
        val g = LoadGeneration(); var last = 0
        repeat(100_000) { last = g.next() }
        assertTrue(g.isCurrent(last)); assertTrue(!g.isCurrent(last - 1))
    }
}
