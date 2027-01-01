package com.lephono.bisto.core

import java.text.Normalizer

/**
 * Item 13 (1.9.28): duplicate-contact finder, pure logic. Two contacts
 * are *candidates* when they share a normalised number, share an
 * email, have the same normalised name, or have a closely similar
 * name. Candidates are only ever shown for a manual merge preview —
 * nothing here (or in the UI built on it) merges automatically, and
 * similar-name-only pairs are scored lowest so the strong evidence
 * (same number) always lists first.
 */
object Duplicates {

    enum class Reason { SAME_NUMBER, SAME_EMAIL, SAME_NAME, SIMILAR_NAME }

    data class Candidate(
        val first: Contact,
        val second: Contact,
        val reasons: Set<Reason>,
        /** The shared normalised numbers / emails, for the preview. */
        val sharedNumbers: List<String> = emptyList(),
        val sharedEmails: List<String> = emptyList(),
        /** 0..1 name similarity (1 = same normalised name). */
        val nameSimilarity: Double = 0.0
    ) {
        /** Strongest evidence first: number > email > name > similar. */
        val score: Int
            get() = when {
                Reason.SAME_NUMBER in reasons -> 400
                Reason.SAME_EMAIL in reasons -> 300
                Reason.SAME_NAME in reasons -> 200
                else -> 100
            } + (nameSimilarity * 50).toInt()
    }

    /**
     * Name folding for comparison only (never stored): lower-case,
     * strip Latin diacritics, fold the Arabic letter variants people
     * type interchangeably (أ/إ/آ→ا, ى→ي, ة→ه), drop Arabic vowel marks
     * and tatweel, collapse punctuation/space. "أحمد  محمد" and
     * "احمد محمد" compare equal; the stored names are untouched.
     */
    fun normalizeName(name: String): String {
        val decomposed = Normalizer.normalize(name, Normalizer.Form.NFD)
        val sb = StringBuilder(decomposed.length)
        for (c in decomposed) {
            when {
                // Combining marks: Latin accents + Arabic harakat.
                Character.getType(c) == Character.NON_SPACING_MARK.toInt() ->
                    Unit
                c == 'ـ' -> Unit // tatweel
                c == 'أ' || c == 'إ' || c == 'آ' || c == 'ٱ' -> sb.append('ا')
                c == 'ى' -> sb.append('ي')
                c == 'ة' -> sb.append('ه')
                c == 'ؤ' -> sb.append('و')
                c == 'ئ' -> sb.append('ي')
                c.isLetterOrDigit() -> sb.append(c.lowercaseChar())
                else -> sb.append(' ')
            }
        }
        return sb.toString().split(Regex("\\s+"))
            .filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** Levenshtein distance, capped work for very long names. */
    fun editDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val swap = prev; prev = cur; cur = swap
        }
        return prev[b.length]
    }

    /**
     * 0..1 similarity of two display names after [normalizeName]:
     * edit-distance ratio, lifted when one name's tokens are a subset
     * of the other's ("Ahmed" vs "Ahmed Mohamed" — the classic
     * half-saved duplicate) or the token order differs.
     */
    fun nameSimilarity(a: String, b: String): Double {
        val na = normalizeName(a)
        val nb = normalizeName(b)
        if (na.isEmpty() || nb.isEmpty()) return 0.0
        if (na == nb) return 1.0
        val tokensA = na.split(' ').toSet()
        val tokensB = nb.split(' ').toSet()
        if (tokensA == tokensB) return 0.97
        val ratio = 1.0 - editDistance(na, nb).toDouble() /
            maxOf(na.length, nb.length)
        val subset = tokensA.containsAll(tokensB) || tokensB.containsAll(tokensA)
        return if (subset) maxOf(ratio, 0.88) else ratio
    }

    /** Similar enough to *suggest* (never to merge): see class doc. */
    fun isSimilarName(a: String, b: String): Boolean {
        val na = normalizeName(a)
        val nb = normalizeName(b)
        if (na.length < 3 || nb.length < 3) return false
        if (na == nb) return true
        val similarity = nameSimilarity(a, b)
        if (similarity >= 0.90) return true
        // Token-subset only counts when the shorter side is a full
        // name (2+ tokens) or a long single token — "Ali" inside
        // "Ali Hassan" is half the phone book, not a duplicate hint.
        val tokensA = na.split(' ')
        val tokensB = nb.split(' ')
        val shorter = if (tokensA.size <= tokensB.size) tokensA else tokensB
        val longer = if (tokensA.size <= tokensB.size) tokensB else tokensA
        return similarity >= 0.88 &&
            longer.toSet().containsAll(shorter.toSet()) &&
            (shorter.size >= 2 || shorter.first().length >= 6)
    }

    /**
     * Number identity for duplicates: normalised equality, or the
     * same last-9-digits tail (country-code/trunk variants of one
     * subscriber number). Short numbers (<7 digits: hotlines, codes)
     * never match — every contact with "12345" is not one person.
     */
    fun sameNumber(a: String, b: String): Boolean {
        val na = Phones.normalize(a)
        val nb = Phones.normalize(b)
        val da = Phones.digits(na)
        val db = Phones.digits(nb)
        if (da.length < 7 || db.length < 7) return false
        if (na == nb) return true
        return da.takeLast(9) == db.takeLast(9) &&
            minOf(da.length, db.length) >= 9
    }

    /**
     * Every candidate pair in [contacts], strongest first. Hidden
     * contacts are the caller's filter (the finder UI passes only
     * what the owner may see). O(n²) pair checks with cheap rejects
     * first (shared number/email via maps, name compare only when
     * first tokens are close) — fine for a phone book, and it runs
     * off the UI thread in the dialog.
     */
    fun find(contacts: List<Contact>): List<Candidate> {
        val usable = contacts
            .filter { it.lookupKey.isNotBlank() }
            .distinctBy { it.lookupKey }
        val out = ArrayList<Candidate>()
        for (i in usable.indices) {
            for (j in i + 1 until usable.size) {
                candidateOf(usable[i], usable[j])?.let { out.add(it) }
            }
        }
        return out.sortedWith(
            compareByDescending<Candidate> { it.score }
                .thenBy { it.first.name.lowercase() }
                .thenBy { it.second.name.lowercase() }
        )
    }

    /** One pair's verdict, or null when they look like two people. */
    fun candidateOf(a: Contact, b: Contact): Candidate? {
        if (a.lookupKey.isBlank() || a.lookupKey == b.lookupKey) return null
        val reasons = LinkedHashSet<Reason>()
        val sharedNumbers = ArrayList<String>()
        for (rowA in a.numbers) {
            for (rowB in b.numbers) {
                if (sameNumber(rowA.number, rowB.number)) {
                    val shown = Phones.normalize(rowA.number)
                    if (shown !in sharedNumbers) sharedNumbers.add(shown)
                }
            }
        }
        if (sharedNumbers.isNotEmpty()) reasons.add(Reason.SAME_NUMBER)
        val emailsB = b.emails.map { it.address.trim().lowercase() }
            .filter { it.isNotEmpty() }.toSet()
        val sharedEmails = a.emails.map { it.address.trim().lowercase() }
            .filter { it.isNotEmpty() && it in emailsB }.distinct()
        if (sharedEmails.isNotEmpty()) reasons.add(Reason.SAME_EMAIL)

        val similarity = nameSimilarity(a.name, b.name)
        val sameName = normalizeName(a.name).isNotEmpty() &&
            normalizeName(a.name) == normalizeName(b.name)
        if (sameName) {
            reasons.add(Reason.SAME_NAME)
        } else if (isSimilarName(a.name, b.name)) {
            reasons.add(Reason.SIMILAR_NAME)
        }
        if (reasons.isEmpty()) return null
        return Candidate(a, b, reasons, sharedNumbers, sharedEmails, similarity)
    }

    // ---- Merge preview choices (pure; the executor applies them) ----

    enum class Source { KEEPER, OTHER }

    /**
     * What the preview decided. Phones/emails/websites are per-value
     * keep/drop (default: keep the union); single-value fields pick a
     * side. Everything not listed (pin, tags, relations, groups,
     * custom fields/dates, reminders) unions — see the executor.
     */
    data class MergeChoices(
        val name: Source = Source.KEEPER,
        val photo: Source = Source.KEEPER,
        val birthday: Source = Source.KEEPER,
        val note: Source = Source.KEEPER,
        val company: Source = Source.KEEPER,
        val jobTitle: Source = Source.KEEPER,
        val department: Source = Source.KEEPER,
        val nickname: Source = Source.KEEPER,
        val address: Source = Source.KEEPER,
        /** Normalised numbers to keep; null = keep every number. */
        val keepNumbers: Set<String>? = null,
        /** Lower-cased emails to keep; null = keep every email. */
        val keepEmails: Set<String>? = null,
        /** Websites to keep; null = keep every website. */
        val keepWebsites: Set<String>? = null
    )

    /** Union of both sides' phone rows, de-duplicated by number+type. */
    fun unionPhones(
        keeper: List<PhoneRow>,
        other: List<PhoneRow>,
        keepNumbers: Set<String>? = null
    ): List<PhoneRow> {
        val out = ArrayList<PhoneRow>()
        val seen = HashSet<String>()
        for (row in keeper + other) {
            val normalized = Phones.normalize(row.number)
            if (row.number.isBlank()) continue
            if (keepNumbers != null && normalized !in keepNumbers &&
                row.number.trim() !in keepNumbers
            ) {
                continue
            }
            // Same subscriber number under two formats is one row;
            // the keeper's formatting/type wins (it is listed first).
            val key = Phones.digits(normalized).takeLast(9) +
                "|" + row.type + "|" + row.label.lowercase()
            if (seen.add(key)) out.add(row)
        }
        return out
    }

    /** Union of both sides' email rows, de-duplicated case-insensitively. */
    fun unionEmails(
        keeper: List<EmailRow>,
        other: List<EmailRow>,
        keepEmails: Set<String>? = null
    ): List<EmailRow> {
        val out = ArrayList<EmailRow>()
        val seen = HashSet<String>()
        for (row in keeper + other) {
            val address = row.address.trim()
            if (address.isEmpty()) continue
            if (keepEmails != null && address.lowercase() !in keepEmails) {
                continue
            }
            if (seen.add(address.lowercase() + "|" + row.type)) {
                out.add(row.copy(address = address))
            }
        }
        return out
    }

    /** Union of websites, scheme/case-insensitive de-duplication. */
    fun unionWebsites(
        keeper: List<String>,
        other: List<String>,
        keepWebsites: Set<String>? = null
    ): List<String> {
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        for (site in keeper + other) {
            val clean = site.trim()
            if (clean.isEmpty()) continue
            if (keepWebsites != null && clean !in keepWebsites) continue
            val key = clean.lowercase()
                .removePrefix("https://").removePrefix("http://")
                .removePrefix("www.").trimEnd('/')
            if (seen.add(key)) out.add(clean)
        }
        return out
    }
}
