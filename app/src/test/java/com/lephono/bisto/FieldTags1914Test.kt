package com.lephono.bisto

import com.lephono.bisto.core.TagDefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.9.14: field-level tags beside each phone/email + legacy migration. */
class FieldTags1914Test {

    @Test
    fun eligibilityByCategory() {
        // Phone tags on numbers, email tags on addresses.
        assertTrue(TagDefs.eligibleForField(TagDefs.PHONE, TagDefs.PHONE))
        assertFalse(TagDefs.eligibleForField(TagDefs.PHONE, TagDefs.EMAIL))
        assertTrue(TagDefs.eligibleForField(TagDefs.EMAIL, TagDefs.EMAIL))
        assertFalse(TagDefs.eligibleForField(TagDefs.EMAIL, TagDefs.PHONE))
        // General / relationship / custom Settings tags label either field.
        assertTrue(TagDefs.eligibleForField(TagDefs.GENERAL, TagDefs.PHONE))
        assertTrue(TagDefs.eligibleForField(TagDefs.RELATIONSHIP, TagDefs.EMAIL))
        assertTrue(TagDefs.eligibleForField("My Club", TagDefs.PHONE))
        assertTrue(TagDefs.eligibleForField("My Club", TagDefs.EMAIL))
    }

    @Test
    fun sameTagAttachesToSeveralFieldsIndependently() {
        val a = TagDefs.FieldAttachment("mobile", TagDefs.PHONE, "0100 111")
        val b = TagDefs.FieldAttachment("mobile", TagDefs.PHONE, "0100 222")
        assertFalse(TagDefs.attachmentKey(a) == TagDefs.attachmentKey(b))
        // Reformatting the same number is the same attachment.
        val reformatted =
            TagDefs.FieldAttachment("mobile", TagDefs.PHONE, "0100111")
        assertEquals(TagDefs.attachmentKey(a), TagDefs.attachmentKey(reformatted))
    }

    @Test
    fun legacyPhoneEmailTagsLandOnFirstField() {
        val additions = TagDefs.legacyFieldAttachments(
            assigned = listOf(
                "mobile" to TagDefs.PHONE,
                "personal" to TagDefs.EMAIL,
                "family" to TagDefs.RELATIONSHIP,
                "vip" to TagDefs.GENERAL
            ),
            existing = emptyList(),
            phones = listOf("", "0100 111", "0100 222"),
            emails = listOf("me@example.com", "work@example.com")
        )
        assertEquals(
            listOf(
                TagDefs.FieldAttachment("mobile", TagDefs.PHONE, "0100 111"),
                TagDefs.FieldAttachment("personal", TagDefs.EMAIL, "me@example.com")
            ),
            additions
        )
    }

    @Test
    fun legacyMigrationSkipsAttachedAndFieldlessTags() {
        val additions = TagDefs.legacyFieldAttachments(
            assigned = listOf(
                "mobile" to TagDefs.PHONE,
                "personal" to TagDefs.EMAIL
            ),
            existing = listOf(
                TagDefs.FieldAttachment("mobile", TagDefs.PHONE, "0100 222")
            ),
            phones = listOf("0100 111"),
            emails = emptyList()
        )
        // Already attached: untouched. No email field: legacy read, kept.
        assertTrue(additions.isEmpty())
    }
}
