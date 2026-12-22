package com.lephono.bisto

import com.lephono.bisto.core.SimBadges
import com.lephono.bisto.core.SimIdentitiesCodec
import com.lephono.bisto.core.SimIdentity
import com.lephono.bisto.core.SimSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SimBatch5Test {

    private val dual = listOf(11, 22)

    @Test
    fun explicitChoiceWinsOverEverything() {
        val d = SimSelection.resolve(22, contactSubId = 11, appSubId = 11, dual)
        assertEquals(22, d.subId)
        assertEquals(SimSelection.Source.EXPLICIT, d.source)
    }

    @Test
    fun contactDefaultWinsWhenCallIsAuto() {
        val d = SimSelection.resolve(null, contactSubId = 22, appSubId = 11, dual)
        assertEquals(22, d.subId)
        assertEquals(SimSelection.Source.CONTACT, d.source)
    }

    @Test
    fun appDefaultWinsWhenContactIsAuto() {
        val d = SimSelection.resolve(null, contactSubId = -1, appSubId = 11, dual)
        assertEquals(11, d.subId)
        assertEquals(SimSelection.Source.APP, d.source)
    }

    @Test
    fun allAutoAsksInsteadOfChoosingSilently() {
        val d = SimSelection.resolve(null, contactSubId = -1, appSubId = -1, dual)
        assertNull(d.subId)
        assertTrue(d.ask)
        assertEquals(SimSelection.Source.ASK, d.source)
    }

    @Test
    fun stalePreferencesFallThrough() {
        // Explicit SIM removed -> contact; contact removed -> app; all stale -> ask.
        assertEquals(
            SimSelection.Source.CONTACT,
            SimSelection.resolve(99, contactSubId = 11, appSubId = 22, dual).source
        )
        assertEquals(
            SimSelection.Source.APP,
            SimSelection.resolve(null, contactSubId = 99, appSubId = 22, dual).source
        )
        assertTrue(SimSelection.resolve(99, contactSubId = 98, appSubId = 97, dual).ask)
    }

    @Test
    fun singleOrNoSimNeverAsks() {
        val single = SimSelection.resolve(null, -1, -1, listOf(11))
        assertEquals(11, single.subId)
        assertEquals(SimSelection.Source.SINGLE, single.source)
        val none = SimSelection.resolve(null, -1, -1, emptyList())
        assertNull(none.subId)
        assertEquals(SimSelection.Source.NONE, none.source)
    }

    @Test
    fun badgeCatalogueHasAtLeastTwentyUniqueShapes() {
        assertTrue(SimBadges.SHAPES.size >= 20)
        assertEquals(SimBadges.SHAPES.size, SimBadges.SHAPES.distinct().size)
        assertEquals("circle", SimBadges.normalize("not-a-shape"))
    }

    @Test
    fun identityCodecRoundTrips() {
        val identity = SimIdentity(
            key = "iccid:abc123",
            subId = 11,
            iccidHash = "abc123",
            carrier = "Vodafone EG",
            slotHistory = listOf(0, 1),
            displayName = "Work\tSIM\nline",
            manualNumber = "+20 100 000 0000",
            description = "وصف",
            badgeShape = "hexagon",
            badgeColor = 0xFF7CC4FF.toInt(),
            isDefault = true
        )
        val decoded = SimIdentitiesCodec.decode(SimIdentitiesCodec.encode(listOf(identity)))
        assertEquals(listOf(identity), decoded)
        assertEquals(emptyList<SimIdentity>(), SimIdentitiesCodec.decode(null))
        assertEquals(emptyList<SimIdentity>(), SimIdentitiesCodec.decode("garbage"))
    }

    @Test
    fun identityMatchingFollowsSimAcrossSlots() {
        val stored = SimIdentity(
            key = "iccid:hash1", subId = 11, iccidHash = "hash1",
            carrier = "Orange", slotHistory = listOf(0), displayName = "Personal"
        )
        // Same ICCID, new subscription id (slot move / reinsert): still found.
        val found = SimIdentitiesCodec.find(listOf(stored), 77, "hash1", "Orange", "")
        assertEquals("Personal", found?.displayName)
        // No ICCID: subscription id matches.
        assertEquals(
            stored,
            SimIdentitiesCodec.find(listOf(stored), 11, "", "Orange", "")
        )
        // Carrier + manual number as last resort.
        val manual = stored.copy(subId = -1, iccidHash = "", manualNumber = "0100 123 4567")
        assertEquals(
            manual,
            SimIdentitiesCodec.find(listOf(manual), 55, "", "orange", "01001234567")
        )
        assertNull(SimIdentitiesCodec.find(listOf(stored), 55, "other", "Vodafone", ""))
    }

    @Test
    fun identityKeyPrefersIccidHash() {
        assertEquals("iccid:h", SimIdentitiesCodec.keyFor(11, "h", "Orange"))
        assertEquals("sub:11:orange", SimIdentitiesCodec.keyFor(11, "", " Orange "))
    }
}
