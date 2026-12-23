package com.lephono.bisto.core

/**
 * Pure tag-definition logic (Batch 10, spec §13). Tags are descriptive
 * labels, NOT relationship links: a "Family" tag says nothing about who is
 * related to whom — that is the Relationship Graph's job. Keeping the two
 * concepts in separate models is deliberate.
 *
 * A tag definition has a category. The seeded categories are relationship,
 * phone and email; the user may invent any other category. Uniqueness is
 * per category, so "Work" can exist as a relationship tag and as an email
 * tag at the same time.
 */
object TagDefs {

    const val GENERAL = "general"
    const val RELATIONSHIP = "relationship"
    const val PHONE = "phone"
    const val EMAIL = "email"

    /** Categories always offered in pickers, in display order. */
    val BUILT_IN_CATEGORIES: List<String> =
        listOf(GENERAL, RELATIONSHIP, PHONE, EMAIL)

    data class Seed(val name: String, val category: String)

    /**
     * Examples seeded once into the global definitions. They are ordinary
     * tags afterwards: rename, recolour, recategorise or delete freely;
     * deleting one never brings it back.
     */
    val SEEDS: List<Seed> = listOf(
        Seed("Family", RELATIONSHIP),
        Seed("Friend", RELATIONSHIP),
        Seed("Work", RELATIONSHIP),
        Seed("Mobile", PHONE),
        Seed("Home", PHONE),
        Seed("Office", PHONE),
        Seed("Personal", EMAIL),
        Seed("Work", EMAIL)
    )

    /** Trim and collapse whitespace; blank becomes [GENERAL]. */
    fun normalizeCategory(raw: String?): String {
        val clean = raw?.trim()?.replace(Regex("\\s+"), " ").orEmpty()
        return if (clean.isBlank()) GENERAL else clean
    }

    fun normalizeName(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ")

    /** Identity of a definition: same category + same name (any case). */
    fun key(category: String, name: String): String =
        normalizeCategory(category).lowercase() + "\u001F" +
            normalizeName(name).lowercase()

    fun sameDefinition(
        categoryA: String, nameA: String,
        categoryB: String, nameB: String
    ): Boolean = key(categoryA, nameA) == key(categoryB, nameB)

    /** True when tags of this category attach to a specific field value. */
    fun isFieldCategory(category: String): Boolean {
        val c = normalizeCategory(category).lowercase()
        return c == PHONE || c == EMAIL
    }

    /** Field kind a category attaches to: "phone", "email", or null. */
    fun fieldKind(category: String): String? =
        when (normalizeCategory(category).lowercase()) {
            PHONE -> PHONE
            EMAIL -> EMAIL
            else -> null
        }

    /**
     * Canonical form of a field value for attachment matching: phone
     * numbers compare by digits (keeping a leading +), emails lowercase.
     */
    fun normalizeFieldValue(kind: String, value: String): String =
        when (kind) {
            PHONE -> {
                val trimmed = value.trim()
                val digits = trimmed.filter { it.isDigit() }
                if (trimmed.startsWith("+")) "+$digits" else digits
            }
            EMAIL -> value.trim().lowercase()
            else -> value.trim()
        }

    fun fieldMatches(kind: String, stored: String, candidate: String): Boolean =
        stored.isNotBlank() &&
            normalizeFieldValue(kind, stored) ==
            normalizeFieldValue(kind, candidate)

    /**
     * Whether a tag may be selected beside a [kind] field ("phone"/"email").
     * Phone-category tags belong to numbers and email-category tags to
     * addresses; general, relationship and custom-category tags (built-in or
     * from Settings) may label either kind of field independently.
     */
    fun eligibleForField(category: String, kind: String): Boolean {
        val own = fieldKind(category)
        return own == null || own == kind
    }

    /** One tag pinned to one field value; the same tag may pin to many. */
    data class FieldAttachment(val tagId: String, val kind: String, val value: String)

    /** Identity of an attachment, for de-duplication. */
    fun attachmentKey(tagId: String, kind: String, value: String): String =
        tagId + "\u001F" + kind + "\u001F" + normalizeFieldValue(kind, value)

    fun attachmentKey(attachment: FieldAttachment): String =
        attachmentKey(attachment.tagId, attachment.kind, attachment.value)

    /**
     * Legacy migration plan (1.9.14): a phone/email-category tag that was
     * assigned at contact level with no field attachment is applied to the
     * contact's first phone number / email address. When there is no such
     * field the tag is left alone (legacy read) rather than dropped.
     * [assigned] is (tagId, category) pairs; returns only the attachments
     * that need to be added.
     */
    fun legacyFieldAttachments(
        assigned: List<Pair<String, String>>,
        existing: List<FieldAttachment>,
        phones: List<String>,
        emails: List<String>
    ): List<FieldAttachment> {
        val attachedIds = existing.map { it.tagId }.toSet()
        val out = ArrayList<FieldAttachment>()
        for ((tagId, category) in assigned) {
            val kind = fieldKind(category) ?: continue
            if (tagId in attachedIds) continue
            val first = (if (kind == PHONE) phones else emails)
                .firstOrNull { it.isNotBlank() }?.trim() ?: continue
            out.add(FieldAttachment(tagId, kind, first))
        }
        return out
    }

    // ---- Staged (not yet saved) inline tags -----------------------------
    // The editor stages a newly invented tag in the selection set; it only
    // becomes a real definition at Save. The encoding carries scope and
    // category so a contact-specific tag can never silently turn global.

    data class Staged(val name: String, val category: String, val global: Boolean)

    private const val SEP = "\u001F"

    fun encodeStaged(name: String, category: String, global: Boolean): String =
        (if (global) "staged-global:" else "staged-local:") +
            normalizeCategory(category) + SEP + normalizeName(name)

    fun isStaged(id: String): Boolean =
        id.startsWith("staged:") || id.startsWith("staged-global:") ||
            id.startsWith("staged-local:")

    /** Decode a staged id; null when [id] is a real definition id. */
    fun decodeStaged(id: String): Staged? = when {
        id.startsWith("staged-global:") -> splitStaged(
            id.removePrefix("staged-global:"), global = true
        )
        id.startsWith("staged-local:") -> splitStaged(
            id.removePrefix("staged-local:"), global = false
        )
        // Legacy in-flight encoding (pre-Batch-10): a plain name that used
        // to become a global general tag at Save. Kept so nothing staged
        // by an older build changes meaning.
        id.startsWith("staged:") -> {
            val name = normalizeName(id.removePrefix("staged:"))
            if (name.isBlank()) null else Staged(name, GENERAL, global = true)
        }
        else -> null
    }

    private fun splitStaged(body: String, global: Boolean): Staged? {
        val parts = body.split(SEP, limit = 2)
        if (parts.size != 2) return null
        val name = normalizeName(parts[1])
        if (name.isBlank()) return null
        return Staged(name, normalizeCategory(parts[0]), global)
    }
}
