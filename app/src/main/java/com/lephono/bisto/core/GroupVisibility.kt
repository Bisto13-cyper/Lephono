package com.lephono.bisto.core

/**
 * Pure contact-group visibility logic (Batch 3, spec §4.1). Keys are
 * [Group.hideKey] values. Kept Android-free so the multi-select behaviour
 * is unit-testable; [com.lephono.bisto.data.GroupPrefs] persists the set.
 *
 * This is contact groups only. Message groups have their own model
 * ([com.lephono.bisto.data.MessageGroups]) and are never affected here.
 */
object GroupVisibility {

    /** Toggle [key] in a multi-selection, returning the new selection. */
    fun toggleSelection(selected: Set<String>, key: String): Set<String> =
        if (key in selected) selected - key else selected + key

    /**
     * Apply Hide Selected / Show Selected: [hide] adds every selected key
     * to [hidden], otherwise removes them. Unselected groups keep their
     * current state; an empty selection changes nothing.
     */
    fun apply(hidden: Set<String>, selected: Set<String>, hide: Boolean): Set<String> =
        if (selected.isEmpty()) hidden
        else if (hide) hidden + selected
        else hidden - selected

    /** How many of [allKeys] are currently hidden / shown. */
    fun hiddenCount(allKeys: Collection<String>, hidden: Set<String>): Int =
        allKeys.count { it in hidden }

    fun shownCount(allKeys: Collection<String>, hidden: Set<String>): Int =
        allKeys.size - hiddenCount(allKeys, hidden)

    /** Selected keys that are currently hidden / shown (for button state). */
    fun selectedHidden(selected: Set<String>, hidden: Set<String>): Int =
        selected.count { it in hidden }

    fun selectedShown(selected: Set<String>, hidden: Set<String>): Int =
        selected.size - selectedHidden(selected, hidden)
}

/**
 * Pure duplicate detection for contact import (Batch 3, spec §5). A card
 * duplicates an existing contact when a normalised number matches, an
 * email matches (case-insensitive), or the name matches and at least one
 * side has no numbers (name-only cards). Nothing here deletes or
 * overwrites: callers skip, merge, or import-as-new only after the user
 * chooses in the confirmation dialog.
 */
object ContactImportMatch {

    data class Existing(
        val name: String,
        val normalizedNumbers: List<String>,
        val emails: List<String>
    )

    fun isDuplicate(
        cardName: String,
        cardNumbers: List<String>,
        cardEmails: List<String>,
        existing: Existing
    ): Boolean {
        val cardNormalized = cardNumbers.map { Phones.normalize(it) }
            .filter { it.isNotEmpty() }
        if (cardNormalized.any { it in existing.normalizedNumbers }) return true
        if (cardEmails.any { email ->
                existing.emails.any { it.equals(email, ignoreCase = true) }
            }
        ) return true
        return cardName.isNotBlank() &&
            existing.name.equals(cardName, ignoreCase = true) &&
            (cardNumbers.isEmpty() || existing.normalizedNumbers.isEmpty())
    }

    fun duplicateCount(
        cards: List<Triple<String, List<String>, List<String>>>,
        existing: List<Existing>
    ): Int = cards.count { (name, numbers, emails) ->
        existing.any { isDuplicate(name, numbers, emails, it) }
    }
}
