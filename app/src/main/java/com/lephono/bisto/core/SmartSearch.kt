package com.lephono.bisto.core

/**
 * One ranked search across contacts, recent calls, call notes and unknown
 * numbers — the "search everything" behind the smart-search screen.
 *
 * Ranking bands (highest first), with small in-band bonuses for kind,
 * frequency and recency that can never cross into the next band:
 *   exact number  >  T9 / name prefix  >  name contains  >
 *   number contains  >  recent (recency + frequency)  >  note text
 *
 * The same number may appear once per [Kind] (a contact who also called
 * recently is two hits — the UI sections them); duplicates inside one kind
 * are collapsed. Unknown hits are call rows with no name, grouped by
 * number, suppressed when the number belongs to a contact or any named
 * call row — by then it is not unknown any more.
 *
 * Pure and deterministic: recency is measured against the newest call in
 * [calls], never the wall clock, so unit tests and the UI agree.
 */
object SmartSearch {

    enum class Kind { CONTACT, RECENT, NOTE, UNKNOWN }

    data class Hit(
        val kind: Kind,
        val number: String,
        val title: String,
        val subtitle: String,
        val score: Int,
        val callId: Long = -1L,
        val contactLookup: String = ""
    )

    // Score bands, 100 apart. Kind bonus + history bonus (max 25) stay
    // under 100 so bands never overlap, and within one band the order is
    // always contact > recent > unknown > note.
    private const val BAND_EXACT = 1000
    private const val BAND_NAME_PREFIX = 900
    private const val BAND_NAME_CONTAINS = 800
    private const val BAND_NUMBER_CONTAINS = 700
    private const val BAND_RECENT = 600
    private const val BAND_NOTE = 500

    private fun kindBonus(kind: Kind): Int = when (kind) {
        Kind.CONTACT -> 60
        Kind.RECENT -> 30
        Kind.UNKNOWN -> 0
        Kind.NOTE -> 0
    }

    /**
     * @param notes (callLogId, note text) pairs, e.g. CallNotes.all().
     *   Several notes may share one callLogId; each is its own hit.
     * @param noteNumbers number for notes whose callLogId has no call row
     *   (e.g. a timed note whose call never reached the log), keyed by the
     *   same id used in [notes]; without it such a hit has no number.
     * @param limit maximum hits returned, after ranking.
     *
     * An empty query returns recent numbers (grouped, newest first) so the
     * search screen opens on something useful instead of a blank list.
     */
    fun search(
        query: String,
        contacts: List<Contact>,
        calls: List<CallRow>,
        notes: List<Pair<Long, String>>,
        limit: Int = 30,
        noteNumbers: Map<Long, String> = emptyMap()
    ): List<Hit> {
        if (limit <= 0) return emptyList()
        val q = query.trim()
        val newest = calls.maxOfOrNull { it.date } ?: 0L

        if (q.isEmpty()) {
            return recentGroups(calls)
                .map { group ->
                    val rep = group.representative
                    Hit(
                        kind = Kind.RECENT,
                        number = rep.number,
                        title = group.displayName ?: rep.number,
                        subtitle = if (group.displayName != null) rep.number else countSuffix(group.count),
                        score = BAND_RECENT + kindBonus(Kind.RECENT) +
                            historyBonus(group, newest),
                        callId = rep.id
                    )
                }
                .sortedWith(hitOrder)
                .take(limit)
        }

        val qDigits = Phones.digits(q)
        val digitQuery = qDigits.isNotEmpty() && q.none { it.isLetter() }
        val qName = T9.normalizeName(q)
        // Normalised form of a typed full number, for exact matching in
        // either national or international dress.
        val qNormalizedDigits = if (qDigits.length >= 7) {
            Phones.digits(Phones.normalize(q))
        } else {
            ""
        }

        val hits = ArrayList<Hit>()

        // ---- Contacts ---------------------------------------------------
        val seenContacts = HashSet<String>()
        for (contact in contacts) {
            val dedupeKey = contact.lookupKey.ifBlank { "id:${contact.id}" }
            if (!seenContacts.add(dedupeKey)) continue
            val best = bestContactMatch(
                contact, q, qDigits, digitQuery, qName, qNormalizedDigits
            ) ?: continue
            hits.add(
                Hit(
                    kind = Kind.CONTACT,
                    number = best.second,
                    title = contact.name.ifBlank { best.second },
                    subtitle = if (contact.name.isNotBlank()) best.second else "",
                    score = best.first + kindBonus(Kind.CONTACT) +
                        if (contact.starred) 5 else 0,
                    contactLookup = contact.lookupKey
                )
            )
        }

        // Numbers that are known, so their unnamed rows are not "unknown".
        val knownNumbers = HashSet<String>()
        for (contact in contacts) {
            for (row in contact.numbers) {
                numberKey(row.normalized, row.number)?.let { knownNumbers.add(it) }
            }
        }
        for (call in calls) {
            if (!call.name.isNullOrBlank()) {
                numberKey(call.normalized, call.number)?.let { knownNumbers.add(it) }
            }
        }

        // ---- Recents + unknowns -----------------------------------------
        for (group in recentGroups(calls)) {
            val rep = group.representative
            val name = group.displayName
            val band = matchBand(
                name = name,
                numbers = listOf(rep.normalized, rep.number),
                qDigits = qDigits,
                digitQuery = digitQuery,
                qName = qName,
                qNormalizedDigits = qNormalizedDigits
            )
            if (band != null) {
                hits.add(
                    Hit(
                        kind = Kind.RECENT,
                        number = rep.number,
                        title = name ?: rep.number,
                        subtitle = if (name != null) rep.number else countSuffix(group.count),
                        score = band + kindBonus(Kind.RECENT) +
                            historyBonus(group, newest),
                        callId = rep.id
                    )
                )
            }

            // Unknown: only the unnamed rows of this number, and only when
            // nobody (contact or named row) claims the number.
            val key = group.key
            if (group.unnamedCount > 0 && key !in knownNumbers) {
                val unknownBand = matchBand(
                    name = null,
                    numbers = listOf(rep.normalized, rep.number),
                    qDigits = qDigits,
                    digitQuery = digitQuery,
                    qName = qName,
                    qNormalizedDigits = qNormalizedDigits
                )
                if (unknownBand != null) {
                    hits.add(
                        Hit(
                            kind = Kind.UNKNOWN,
                            number = rep.number,
                            title = rep.number,
                            subtitle = countSuffix(group.unnamedCount),
                            score = unknownBand + kindBonus(Kind.UNKNOWN) +
                                historyBonus(group, newest),
                            callId = group.latestUnnamed?.id ?: rep.id
                        )
                    )
                }
            }
        }

        // ---- Notes --------------------------------------------------------
        val callsById = calls.associateBy { it.id }
        val seenNotes = HashSet<Pair<Long, String>>()
        for ((callId, text) in notes) {
            if (text.isBlank() || !seenNotes.add(callId to text.trim())) continue
            val noteName = T9.normalizeName(text)
            val matches = when {
                digitQuery -> Phones.digits(text).contains(qDigits)
                qName.isNotEmpty() -> noteName.contains(qName)
                else -> text.contains(q, ignoreCase = true)
            }
            if (!matches) continue
            val call = callsById[callId]
            val prefixBonus = if (qName.isNotEmpty() && noteName.startsWith(qName)) 20 else 0
            val noteNumber = call?.number ?: noteNumbers[callId] ?: ""
            hits.add(
                Hit(
                    kind = Kind.NOTE,
                    number = noteNumber,
                    title = call?.name?.takeIf { it.isNotBlank() }
                        ?: noteNumber.takeIf { it.isNotBlank() }
                        ?: text.trim().take(60),
                    subtitle = text.trim().take(80),
                    score = BAND_NOTE + kindBonus(Kind.NOTE) + prefixBonus,
                    callId = callId
                )
            )
        }

        return hits.sortedWith(hitOrder).take(limit)
    }

    private val hitOrder: Comparator<Hit> =
        compareByDescending<Hit> { it.score }
            .thenBy { it.kind.ordinal }
            .thenBy { it.title.lowercase() }
            .thenBy { it.number }

    // ---- Matching ---------------------------------------------------------

    /**
     * Best band for one contact and the number to show for it, or null when
     * the contact does not match at all.
     */
    private fun bestContactMatch(
        contact: Contact,
        q: String,
        qDigits: String,
        digitQuery: Boolean,
        qName: String,
        qNormalizedDigits: String
    ): Pair<Int, String>? {
        var bestBand: Int? = null
        var bestNumber = contact.primary?.number ?: ""

        for (row in contact.numbers) {
            val band = numberBand(row.normalized, row.number, qDigits, qNormalizedDigits)
            if (band != null && (bestBand == null || band > bestBand)) {
                bestBand = band
                bestNumber = row.number
            }
        }

        val nameBand = nameBand(contact.name, contact.keys, qDigits, digitQuery, qName)
        if (nameBand != null && (bestBand == null || nameBand > bestBand)) {
            bestBand = nameBand
            if (bestNumber.isEmpty()) bestNumber = contact.primary?.number ?: ""
        }

        // A text query can also match the raw number as typed ("0101" inside
        // "ahmed 0101" style queries); numberBand already covers digit part.
        if (bestBand == null && !digitQuery && qDigits.length >= 3) {
            for (row in contact.numbers) {
                if (Phones.digits(row.number).contains(qDigits) ||
                    Phones.digits(row.normalized).contains(qDigits)
                ) {
                    bestBand = BAND_NUMBER_CONTAINS
                    bestNumber = row.number
                    break
                }
            }
        }

        return bestBand?.let { it to bestNumber }
    }

    /** Band for a (possibly unnamed) call group. */
    private fun matchBand(
        name: String?,
        numbers: List<String>,
        qDigits: String,
        digitQuery: Boolean,
        qName: String,
        qNormalizedDigits: String
    ): Int? {
        var best: Int? = null
        for (number in numbers) {
            val band = numberBand(number, number, qDigits, qNormalizedDigits)
            if (band != null && (best == null || band > best)) best = band
        }
        if (!name.isNullOrBlank()) {
            val band = nameBand(name, T9.keysFor(name), qDigits, digitQuery, qName)
            if (band != null && (best == null || band > best)) best = band
        }
        return best
    }

    /**
     * Exact-number and number-contains bands for one stored number.
     * Exact needs a full-length query (>=7 digits) whose normalised digits
     * equal the stored number's, so "01012345678" exactly matches a contact
     * stored as "+201012345678" and vice versa.
     */
    private fun numberBand(
        normalized: String,
        raw: String,
        qDigits: String,
        qNormalizedDigits: String
    ): Int? {
        if (qDigits.isEmpty()) return null
        val storedDigits = Phones.digits(normalized).ifEmpty { Phones.digits(raw) }
        if (storedDigits.isEmpty()) return null
        if (qNormalizedDigits.isNotEmpty() &&
            (storedDigits == qNormalizedDigits || storedDigits == qDigits)
        ) {
            return BAND_EXACT
        }
        if (storedDigits.contains(qDigits) || Phones.digits(raw).contains(qDigits)) {
            return BAND_NUMBER_CONTAINS
        }
        return null
    }

    /**
     * Name bands: for a digit query the name is matched through its T9 keys
     * (prefix beats contains); for a text query through the normalised name
     * (Arabic variants and German umlauts already folded by [T9]).
     */
    private fun nameBand(
        name: String,
        keys: List<String>,
        qDigits: String,
        digitQuery: Boolean,
        qName: String
    ): Int? {
        if (name.isBlank()) return null
        if (digitQuery) {
            if (qDigits.isEmpty()) return null
            val allKeys = if (keys.isNotEmpty()) keys else T9.keysFor(name)
            return when {
                allKeys.any { it.startsWith(qDigits) } -> BAND_NAME_PREFIX
                allKeys.any { it.contains(qDigits) } -> BAND_NAME_CONTAINS
                else -> null
            }
        }
        if (qName.isEmpty()) return null
        val normalized = T9.normalizeName(name)
        // Word-prefix counts as prefix: "ahm" finds "Mohamed Ahmed" high.
        val words = name.split(Regex("\\s+")).map { T9.normalizeName(it) }
        return when {
            normalized.startsWith(qName) || words.any { it.startsWith(qName) } ->
                BAND_NAME_PREFIX
            normalized.contains(qName) -> BAND_NAME_CONTAINS
            else -> null
        }
    }

    // ---- Recent grouping ----------------------------------------------------

    private class Group(
        val key: String,
        val representative: CallRow,
        val displayName: String?,
        val count: Int,
        val unnamedCount: Int,
        val latestUnnamed: CallRow?,
        val latestDate: Long
    )

    /** Group key: normalised number, falling back to raw digits. */
    private fun numberKey(normalized: String, raw: String): String? {
        val n = normalized.ifBlank { Phones.normalize(raw) }
        val d = Phones.digits(n)
        return if (d.isEmpty()) null else d
    }

    private fun recentGroups(calls: List<CallRow>): List<Group> {
        val byKey = LinkedHashMap<String, MutableList<CallRow>>()
        for (call in calls) {
            val key = numberKey(call.normalized, call.number) ?: continue
            byKey.getOrPut(key) { ArrayList() }.add(call)
        }
        return byKey.map { (key, rows) ->
            val sorted = rows.sortedByDescending { it.date }
            val representative = sorted.first()
            // Most recent named row wins the title, even if the very latest
            // row arrived unnamed (SIM/contact hiccup).
            val displayName = sorted.firstOrNull { !it.name.isNullOrBlank() }?.name
            val unnamed = sorted.filter { it.name.isNullOrBlank() }
            Group(
                key = key,
                representative = representative,
                displayName = displayName,
                count = rows.size,
                unnamedCount = unnamed.size,
                latestUnnamed = unnamed.firstOrNull(),
                latestDate = representative.date
            )
        }
    }

    /**
     * In-band bonus (max 25): frequent numbers and fresh numbers first.
     * Recency decays over 90 days measured from the newest call in the set.
     */
    private fun historyBonus(group: Group, newest: Long): Int {
        val frequency = minOf(group.count, 10)
        val ageDays = if (newest > 0L && group.latestDate > 0L) {
            ((newest - group.latestDate) / 86_400_000L).coerceAtLeast(0L)
        } else {
            91L
        }
        val recency = when {
            ageDays == 0L -> 15
            ageDays <= 1L -> 12
            ageDays <= 7L -> 8
            ageDays <= 30L -> 4
            ageDays <= 90L -> 2
            else -> 0
        }
        return frequency + recency
    }

    /** "×3" for a repeated unknown number; empty for a single call. */
    private fun countSuffix(count: Int): String =
        if (count > 1) "×$count" else ""
}
