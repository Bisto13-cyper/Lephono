package com.lephono.bisto

import com.lephono.bisto.core.TagDefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch 10: tag categories, seeding, staged scope, field attachment. */
class Batch10Test {

    @Test
    fun seedsCoverSpecExamples() {
        val byCategory = TagDefs.SEEDS.groupBy { it.category }
            .mapValues { (_, v) -> v.map { it.name }.toSet() }
        assertEquals(setOf("Family", "Friend", "Work"), byCategory[TagDefs.RELATIONSHIP])
        assertEquals(setOf("Mobile", "Home", "Office"), byCategory[TagDefs.PHONE])
        assertEquals(setOf("Personal", "Work"), byCategory[TagDefs.EMAIL])
    }

    @Test
    fun sameNameInDifferentCategoriesIsDifferentTag() {
        assertFalse(
            TagDefs.sameDefinition(
                TagDefs.RELATIONSHIP, "Work", TagDefs.EMAIL, "Work"
            )
        )
        assertTrue(
            TagDefs.sameDefinition(
                TagDefs.EMAIL, "work", TagDefs.EMAIL, " Work "
            )
        )
    }

    @Test
    fun categoryNormalization() {
        assertEquals(TagDefs.GENERAL, TagDefs.normalizeCategory(null))
        assertEquals(TagDefs.GENERAL, TagDefs.normalizeCategory("  "))
        assertEquals("My  Club".replace("  ", " "), TagDefs.normalizeCategory(" My   Club "))
        assertTrue(TagDefs.isFieldCategory(TagDefs.PHONE))
        assertTrue(TagDefs.isFieldCategory("Email"))
        assertFalse(TagDefs.isFieldCategory(TagDefs.RELATIONSHIP))
        assertEquals(TagDefs.PHONE, TagDefs.fieldKind("phone"))
        assertNull(TagDefs.fieldKind(TagDefs.GENERAL))
    }

    @Test
    fun stagedScopeAndCategoryRoundTrip() {
        val local = TagDefs.encodeStaged("Gym buddy", "Hobbies", global = false)
        val decodedLocal = TagDefs.decodeStaged(local)!!
        assertEquals("Gym buddy", decodedLocal.name)
        assertEquals("Hobbies", decodedLocal.category)
        assertFalse(decodedLocal.global)

        val global = TagDefs.encodeStaged("Mobile", TagDefs.PHONE, global = true)
        val decodedGlobal = TagDefs.decodeStaged(global)!!
        assertTrue(decodedGlobal.global)
        assertEquals(TagDefs.PHONE, decodedGlobal.category)

        // Names containing separators of other encodings survive.
        val tricky = TagDefs.encodeStaged("a:b|c", TagDefs.GENERAL, global = false)
        assertEquals("a:b|c", TagDefs.decodeStaged(tricky)!!.name)
    }

    @Test
    fun legacyStagedKeepsOldMeaning() {
        val decoded = TagDefs.decodeStaged("staged:Old tag")!!
        assertEquals("Old tag", decoded.name)
        assertEquals(TagDefs.GENERAL, decoded.category)
        assertTrue(decoded.global)
        assertNull(TagDefs.decodeStaged("some-real-id"))
        assertNull(TagDefs.decodeStaged("staged:  "))
        assertTrue(TagDefs.isStaged("staged-local:x"))
        assertFalse(TagDefs.isStaged("local:abc"))
    }

    @Test
    fun fieldMatchingNormalizes() {
        assertTrue(
            TagDefs.fieldMatches(TagDefs.PHONE, "+20 100-234 5678", "+201002345678")
        )
        assertFalse(
            TagDefs.fieldMatches(TagDefs.PHONE, "0100 234", "0100 235")
        )
        assertTrue(
            TagDefs.fieldMatches(TagDefs.EMAIL, "Me@Example.com", "me@example.com")
        )
        assertFalse(TagDefs.fieldMatches(TagDefs.EMAIL, "", "me@example.com"))
    }
}
