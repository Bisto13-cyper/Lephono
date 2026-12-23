package com.lephono.bisto

import com.lephono.bisto.core.CallSim
import com.lephono.bisto.core.CallSimCandidate
import com.lephono.bisto.core.CallSimRef
import com.lephono.bisto.core.CallSimResult
import com.lephono.bisto.core.ContactCopyValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/** 1.9.18: call-history SIM mapping + contact copy-value extraction. */
class CallSimTest {

    private val work = CallSimCandidate(
        subId = 11, slot = 0, label = "Work", carrier = "Vodafone",
        number = "+201001234567", accountIds = setOf("acct-work"),
        badgeShape = "star", badgeColor = 0xFF112233.toInt(),
        current = true, identityKey = "iccid:aaa"
    )
    private val personal = CallSimCandidate(
        subId = 22, slot = 1, label = "Personal", carrier = "Orange",
        accountIds = setOf("acct-personal"), current = true,
        identityKey = "iccid:bbb"
    )
    private val removed = CallSimCandidate(
        subId = 33, slot = 1, label = "Old travel SIM", carrier = "Etisalat",
        manualNumber = "01098765432", iccidHash = sha256("8991001234567890123"),
        badgeShape = "leaf", current = false, identityKey = "iccid:ccc"
    )
    private val all = listOf(work, personal, removed)

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    @Test
    fun subscriptionIdMapsToIdentityLabelBadgeColour() {
        val r = CallSim.resolve(CallSimRef(subscriptionId = 11), all)!!
        assertEquals("Work", r.label)
        assertEquals(0, r.slot)
        assertEquals("star", r.badgeShape)
        assertEquals(0xFF112233.toInt(), r.badgeColor)
        assertTrue(r.current)
        assertEquals(CallSimResult.Source.IDENTITY, r.source)
    }

    @Test
    fun phoneAccountHandleIdMapsToCurrentLine() {
        val r = CallSim.resolve(
            CallSimRef(phoneAccountId = "acct-personal"), all
        )!!
        assertEquals("Personal", r.label)
        assertEquals(1, r.slot)
    }

    @Test
    fun phoneAccountIdEqualToSubIdMaps() {
        val r = CallSim.resolve(CallSimRef(phoneAccountId = "22"), all)!!
        assertEquals("Personal", r.label)
    }

    @Test
    fun removedSimKeepsItsOwnIdentityNotTheSlotOccupant() {
        // Slot 1 now holds Personal, but the call was on the removed SIM.
        val r = CallSim.resolve(CallSimRef(subscriptionId = 33), all)!!
        assertEquals("Old travel SIM", r.label)
        assertFalse(r.current)
        assertEquals("leaf", r.badgeShape)
    }

    @Test
    fun iccidAccountIdMatchesStoredHash() {
        val r = CallSim.resolve(
            CallSimRef(phoneAccountId = "8991001234567890123"), all
        )!!
        assertEquals("Old travel SIM", r.label)
        assertFalse(r.current)
    }

    @Test
    fun accountAddressMatchesOwnNumberUniquely() {
        val r = CallSim.resolve(
            CallSimRef(phoneAccountAddress = "tel:+201001234567"), all
        )!!
        assertEquals("Work", r.label)
    }

    @Test
    fun slotOnlyIsAnHonestSlotLabelNotAnIdentity() {
        val r = CallSim.resolve(CallSimRef(slot = 1), all)!!
        assertEquals("SIM 2", r.label)
        assertEquals(-1, r.subId)
        assertEquals(CallSimResult.Source.SLOT_ONLY, r.source)
    }

    @Test
    fun unknownOrEmptyRefIsUnavailableNeverGuessed() {
        assertNull(CallSim.resolve(CallSimRef(), all))
        assertNull(CallSim.resolve(CallSimRef(phoneAccountId = "nope"), all))
        assertNull(CallSim.resolve(CallSimRef(subscriptionId = 99), all))
        // A component name alone names the telephony service, not a SIM.
        assertNull(
            CallSim.resolve(
                CallSimRef(
                    phoneAccountComponent =
                        "com.android.phone/.TelephonyConnectionService"
                ),
                all
            )
        )
        assertNull(CallSim.resolve(CallSimRef(subscriptionId = 11), emptyList()))
    }

    @Test
    fun ambiguousMatchIsUnavailable() {
        val dup = work.copy(label = "Other", identityKey = "iccid:ddd")
        assertNull(
            CallSim.resolve(CallSimRef(subscriptionId = 11), listOf(work, dup))
        )
    }

    @Test
    fun blankLabelFallsBackToCarrierThenSlot() {
        val carrierOnly = personal.copy(label = "")
        assertEquals(
            "Orange",
            CallSim.resolve(CallSimRef(subscriptionId = 22), listOf(carrierOnly))!!.label
        )
        val bare = personal.copy(label = "", carrier = "")
        assertEquals(
            "SIM 2",
            CallSim.resolve(CallSimRef(subscriptionId = 22), listOf(bare))!!.label
        )
    }

    // ---- copy-value extraction: value only, no label/formatting ----

    @Test
    fun phoneCopyIsStoredNumberWithoutFormatting() {
        assertEquals(
            "+201001234567",
            ContactCopyValues.value(
                ContactCopyValues.Kind.PHONE, " +20 100-123 (4567) "
            )
        )
        assertEquals(
            "01012345678",
            ContactCopyValues.value(
                ContactCopyValues.Kind.PHONE, "Mobile: 010 1234 5678", "Mobile"
            )
        )
        assertNull(ContactCopyValues.value(ContactCopyValues.Kind.PHONE, "  "))
        assertNull(ContactCopyValues.value(ContactCopyValues.Kind.PHONE, "abc"))
    }

    @Test
    fun emailCopyExtractsAddressOnly() {
        assertEquals(
            "layla@example.com",
            ContactCopyValues.value(
                ContactCopyValues.Kind.EMAIL, "Work: <layla@example.com>", "Work"
            )
        )
        assertNull(
            ContactCopyValues.value(ContactCopyValues.Kind.EMAIL, "not an email")
        )
    }

    @Test
    fun linkAndCustomCopyValueOnly() {
        assertEquals(
            "https://example.com/a",
            ContactCopyValues.value(
                ContactCopyValues.Kind.LINK, "<https://example.com/a> "
            )
        )
        assertEquals(
            "12345",
            ContactCopyValues.value(
                ContactCopyValues.Kind.CUSTOM, "Code: 12345", "Code"
            )
        )
        assertEquals(
            "12345",
            ContactCopyValues.value(ContactCopyValues.Kind.CUSTOM, "12345", "Code")
        )
    }

    @Test
    fun nameCopyTrimsAndCollapsesSpaces() {
        assertEquals(
            "Layla Ahmed",
            ContactCopyValues.value(ContactCopyValues.Kind.NAME, "  Layla   Ahmed ")
        )
        assertNull(ContactCopyValues.value(ContactCopyValues.Kind.NAME, ""))
        assertNull(ContactCopyValues.value(ContactCopyValues.Kind.NAME, null))
    }
}
