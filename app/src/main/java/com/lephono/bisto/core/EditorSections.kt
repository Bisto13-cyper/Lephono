package com.lephono.bisto.core

/**
 * Item 5 (1.9.26): Create/Edit contact form organisation, pure logic.
 *
 * Both the create form and the detail staged editor present the same
 * eight collapsible sections in the same order, every one collapsed
 * when the form opens, any number open at once. Field state lives in
 * the screens (hoisted), never inside a section body, so collapsing
 * a section cannot lose data and Save always sees collapsed values.
 */
object EditorSections {

    enum class Section {
        PERSONAL, PHONES, EMAIL, WORK, ADDRESS,
        RELATIONSHIPS, TAGS_GROUPS, OTHER
    }

    /** Canonical order, identical in create and edit. */
    val ORDER: List<Section> = Section.entries.toList()

    /** All collapsed initially (both create and edit). */
    fun initialExpanded(): Set<Section> = emptySet()

    /** Multi-open: toggling one section never closes another. */
    fun toggled(expanded: Set<Section>, section: Section): Set<Section> =
        if (section in expanded) expanded - section else expanded + section

    fun isExpanded(expanded: Set<Section>, section: Section): Boolean =
        section in expanded

    /**
     * Header summary from the section's filled values: the first
     * non-blank value wins (e.g. the name, the first number), else a
     * count summary is built by [countSummary]. Blank = nothing set,
     * so the header shows no summary rather than a fabricated one.
     */
    fun firstFilled(values: List<String>): String =
        values.map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: ""

    fun filledCount(values: List<String>): Int =
        values.count { it.isNotBlank() }

    /**
     * Join the non-blank summary parts for a header line, capped so a
     * long value cannot push the expand indicator off screen.
     */
    fun summary(parts: List<String>, maxChars: Int = 60): String {
        val joined = parts.map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" · ")
        return if (joined.length <= maxChars) joined
        else joined.take(maxChars).trimEnd() + "…"
    }
}
