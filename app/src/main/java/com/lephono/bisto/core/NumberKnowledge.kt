package com.lephono.bisto.core

/**
 * Local, offline knowledge about a phone number: country, region, carrier,
 * kind and a heuristic spam-risk score. No network, no database — everything
 * below is a small hand-kept table plus pattern checks, so it works in the
 * call-screening path and on a plane.
 *
 * Egypt is the home market and gets the detail (mobile carriers, landline
 * area codes, toll-free / premium ranges). Other countries resolve to a
 * country name and, where the mobile prefix plan is unambiguous, a kind.
 *
 * [Info.riskReasons] are stable machine codes, not prose — the UI maps them
 * to `reason_*` strings:
 * private_number, premium_rate, short_code, invalid_length,
 * repeated_digits, sequential_digits, many_missed, frequent_unknown,
 * unknown_international.
 *
 * Carrier means "the network the prefix was originally allocated to".
 * Number portability means the current carrier can differ; the UI should
 * present it as the original network, not a live lookup.
 */
object NumberKnowledge {

    data class Info(
        val country: String,
        val region: String,
        val carrier: String,
        val kind: String,
        val riskScore: Int,
        val riskReasons: List<String>,
        val prefix: String
    )

    const val KIND_MOBILE = "mobile"
    const val KIND_LANDLINE = "landline"
    const val KIND_TOLLFREE = "tollfree"
    const val KIND_PREMIUM = "premium"
    const val KIND_SHORT = "short"
    const val KIND_UNKNOWN = "unknown"
    const val KIND_PRIVATE = "private"

    const val REASON_PRIVATE = "private_number"
    const val REASON_PREMIUM = "premium_rate"
    const val REASON_SHORT = "short_code"
    const val REASON_INVALID_LENGTH = "invalid_length"
    const val REASON_REPEATED = "repeated_digits"
    const val REASON_SEQUENTIAL = "sequential_digits"
    const val REASON_MANY_MISSED = "many_missed"
    const val REASON_FREQUENT_UNKNOWN = "frequent_unknown"
    const val REASON_UNKNOWN_INTERNATIONAL = "unknown_international"

    /** Egypt mobile prefixes (national form) -> original carrier. */
    private val EGYPT_MOBILE: Map<String, String> = mapOf(
        "010" to "Vodafone Egypt",
        "011" to "e& Egypt (Etisalat)",
        "012" to "Orange Egypt",
        "015" to "WE"
    )

    /**
     * Egypt landline area codes (national form, trunk 0 included) -> region.
     * Region only: a landline says where the line is registered, not where
     * the caller is standing.
     */
    private val EGYPT_LANDLINE: Map<String, String> = mapOf(
        "02" to "Cairo/Giza",
        "03" to "Alexandria",
        "040" to "Tanta",
        "045" to "Damanhur",
        "046" to "Marsa Matruh",
        "047" to "Kafr El Sheikh",
        "048" to "Shebin El Kom",
        "050" to "Mansoura",
        "055" to "Zagazig",
        "057" to "Damietta",
        "062" to "Suez",
        "064" to "Ismailia",
        "065" to "Hurghada/Red Sea",
        "066" to "Port Said",
        "068" to "Arish",
        "082" to "Beni Suef",
        "084" to "Fayoum",
        "086" to "Minya",
        "088" to "Assiut",
        "092" to "Sohag",
        "093" to "Qena",
        "095" to "Luxor",
        "097" to "Aswan"
    )

    /** Country calling codes (digits, no +) -> country. Longest match wins. */
    private val COUNTRY_CODES: Map<String, String> = mapOf(
        "20" to "Egypt",
        "966" to "Saudi Arabia",
        "971" to "UAE",
        "965" to "Kuwait",
        "974" to "Qatar",
        "973" to "Bahrain",
        "968" to "Oman",
        "962" to "Jordan",
        "961" to "Lebanon",
        "963" to "Syria",
        "964" to "Iraq",
        "970" to "Palestine",
        "218" to "Libya",
        "249" to "Sudan",
        "212" to "Morocco",
        "213" to "Algeria",
        "216" to "Tunisia",
        "49" to "Germany",
        "44" to "United Kingdom",
        "33" to "France",
        "39" to "Italy",
        "34" to "Spain",
        "90" to "Turkey",
        "1" to "USA/Canada",
        "7" to "Russia/Kazakhstan",
        "86" to "China",
        "91" to "India",
        "92" to "Pakistan",
        "880" to "Bangladesh",
        "234" to "Nigeria",
        "254" to "Kenya"
    )

    /**
     * Mobile prefixes per country code, matched against the national
     * significant number (country code removed, trunk 0 removed). Only
     * plans where the prefix alone decides are listed; anything else stays
     * [KIND_UNKNOWN] rather than guessing landline vs mobile.
     */
    private val MOBILE_PREFIXES: Map<String, List<String>> = mapOf(
        "966" to listOf("5"),          // Saudi mobiles 05x
        "971" to listOf("5"),          // UAE 05x
        "965" to listOf("5", "6", "9"),// Kuwait
        "974" to listOf("3", "5", "6", "7"), // Qatar
        "973" to listOf("3", "6"),     // Bahrain
        "968" to listOf("7", "9"),     // Oman
        "962" to listOf("7"),          // Jordan 07x
        "961" to listOf("3", "7", "8"),// Lebanon
        "963" to listOf("9"),          // Syria 09x
        "964" to listOf("7"),          // Iraq 07x
        "970" to listOf("5"),          // Palestine 05x
        "218" to listOf("9"),          // Libya 09x
        "249" to listOf("9", "1"),     // Sudan
        "212" to listOf("6", "7"),     // Morocco 06/07
        "213" to listOf("5", "6", "7"),// Algeria
        "216" to listOf("2", "4", "5", "9"), // Tunisia
        "49" to listOf("15", "16", "17"),    // Germany 015x/016x/017x
        "44" to listOf("7"),           // UK 07x
        "33" to listOf("6", "7"),      // France 06/07
        "39" to listOf("3"),           // Italy 3xx
        "34" to listOf("6", "7"),      // Spain 6xx/7xx
        "90" to listOf("5"),           // Turkey 05x
        "86" to listOf("1"),           // China 1xx
        "91" to listOf("6", "7", "8", "9"),  // India
        "92" to listOf("3"),           // Pakistan 03x
        "880" to listOf("1"),          // Bangladesh 01x
        "234" to listOf("7", "8", "9"),// Nigeria
        "254" to listOf("1", "7")      // Kenya 01x/07x
    )

    /**
     * Well-known premium-rate ranges, as full international digit prefixes.
     * Egypt 0900/0901 are handled in national form below; these cover the
     * foreign ranges a spam call is most likely to arrive from.
     */
    private val PREMIUM_INTL_PREFIXES: List<String> = listOf(
        "1900",   // USA/Canada 1-900
        "449",    // UK 09
        "490900", // Germany 0900
        "3389",   // France 089x
        "34803", "34806", "34807", "34905" // Spain premium
    )

    private val PRIVATE_TOKENS = setOf(
        "", "-1", "-2", "private", "unknown", "withheld", "anonymous",
        "restricted", "unavailable", "no number", "غير معروف", "رقم خاص"
    )

    /**
     * Analyse [number] in any form the app stores (national, +international,
     * Arabic-Indic digits, short code, blank/private).
     *
     * [knownContact] suppresses the "unknown caller" heuristics and caps the
     * score: a saved contact with a funny-looking number is still a saved
     * contact. [callCount] is total calls seen from this number,
     * [missedCount] how many of them were missed/never answered.
     */
    fun analyze(
        number: String,
        knownContact: Boolean = false,
        callCount: Int = 0,
        missedCount: Int = 0
    ): Info {
        val raw = number.trim()
        val digits = Phones.digits(raw)

        // Withheld / no handle at all.
        if (raw.lowercase() in PRIVATE_TOKENS || (digits.isEmpty() && raw.isEmpty())) {
            return finish(
                country = "", region = "", carrier = "", kind = KIND_PRIVATE,
                prefix = "", reasons = listOf(REASON_PRIVATE), base = 45,
                knownContact = knownContact, callCount = callCount,
                missedCount = missedCount, digitPattern = ""
            )
        }
        // Alphanumeric sender ID ("Vodafone", a bank name): not a number.
        if (digits.isEmpty()) {
            return Info("", "", "", KIND_UNKNOWN, 0, emptyList(), "")
        }

        val normalized = Phones.normalize(raw)
        val intlDigits = if (normalized.startsWith("+")) Phones.digits(normalized) else ""

        // Short codes / hotlines / USSD-ish codes: 3-6 digits, no country code.
        // (1-2 digits is not diallable at all; still "short", just odder.)
        if (intlDigits.isEmpty() && digits.length <= 6) {
            val reasons = ArrayList<String>()
            var score = 20
            reasons.add(REASON_SHORT)
            if (digits.length < 3) {
                reasons.add(REASON_INVALID_LENGTH)
                score += 20
            }
            return finish(
                country = "Egypt", region = "", carrier = "", kind = KIND_SHORT,
                prefix = digits, reasons = reasons, base = score,
                knownContact = knownContact, callCount = callCount,
                missedCount = missedCount, digitPattern = digits
            )
        }

        // Egypt, in national form (0...) derived from either input form.
        val egyptNational: String? = when {
            intlDigits.startsWith("20") -> "0" + intlDigits.drop(2)
            intlDigits.isEmpty() && digits.startsWith("0") -> digits
            else -> null
        }
        if (egyptNational != null) {
            return analyzeEgypt(
                egyptNational, knownContact, callCount, missedCount
            )
        }

        // Other international numbers.
        if (intlDigits.isNotEmpty()) {
            return analyzeInternational(
                intlDigits, knownContact, callCount, missedCount
            )
        }

        // National-looking but not Egyptian-shaped (no trunk 0, 7+ digits):
        // Phones.normalize would normally have claimed these, so this is a
        // bare subscriber number. Report unknown, flag odd lengths.
        val reasons = ArrayList<String>()
        var score = 10
        if (digits.length !in 7..15) {
            reasons.add(REASON_INVALID_LENGTH)
            score += 25
        }
        return finish(
            country = "", region = "", carrier = "", kind = KIND_UNKNOWN,
            prefix = "", reasons = reasons, base = score,
            knownContact = knownContact, callCount = callCount,
            missedCount = missedCount, digitPattern = digits
        )
    }

    private fun analyzeEgypt(
        national: String,
        knownContact: Boolean,
        callCount: Int,
        missedCount: Int
    ): Info {
        val reasons = ArrayList<String>()
        var score = 0
        var region = ""
        var carrier = ""
        var kind = KIND_UNKNOWN
        var prefix = ""

        when {
            national.startsWith("0800") -> {
                kind = KIND_TOLLFREE
                prefix = "0800"
                if (national.length != 11) {
                    reasons.add(REASON_INVALID_LENGTH); score += 35
                }
            }
            national.startsWith("0900") || national.startsWith("0901") ||
                national.startsWith("0988") -> {
                kind = KIND_PREMIUM
                prefix = national.take(4)
                reasons.add(REASON_PREMIUM); score += 55
                if (national.length !in 10..11) {
                    reasons.add(REASON_INVALID_LENGTH); score += 20
                }
            }
            national.startsWith("01") -> {
                kind = KIND_MOBILE
                prefix = national.take(3)
                carrier = EGYPT_MOBILE[prefix] ?: ""
                if (national.length != 11) {
                    reasons.add(REASON_INVALID_LENGTH); score += 35
                }
            }
            else -> {
                // Longest area-code match (02/03 before 0xx).
                val area = EGYPT_LANDLINE.keys
                    .filter { national.startsWith(it) }
                    .maxByOrNull { it.length }
                if (area != null) {
                    kind = KIND_LANDLINE
                    prefix = area
                    region = EGYPT_LANDLINE[area] ?: ""
                    // 02/03 numbers are 9-10 digits total, 0xx are 9-10 too
                    // (6-7 digit subscriber part).
                    if (national.length !in 9..10) {
                        reasons.add(REASON_INVALID_LENGTH); score += 35
                    }
                } else {
                    // Egyptian-shaped (trunk 0 / +20) but no known range.
                    prefix = national.take(3)
                    reasons.add(REASON_INVALID_LENGTH); score += 30
                }
            }
        }

        return finish(
            country = "Egypt", region = region, carrier = carrier, kind = kind,
            prefix = prefix, reasons = reasons, base = score,
            knownContact = knownContact, callCount = callCount,
            missedCount = missedCount,
            // Pattern checks run on the subscriber part so the shared
            // 010/02 prefix cannot create or hide a run.
            digitPattern = national.drop(prefix.length)
        )
    }

    private fun analyzeInternational(
        intlDigits: String,
        knownContact: Boolean,
        callCount: Int,
        missedCount: Int
    ): Info {
        val reasons = ArrayList<String>()
        var score = 0

        val cc = COUNTRY_CODES.keys
            .filter { intlDigits.startsWith(it) }
            .maxByOrNull { it.length }
        val country = cc?.let { COUNTRY_CODES[it] } ?: ""
        val national = if (cc != null) intlDigits.drop(cc.length) else intlDigits
        // National significant number: drop a trunk 0 some senders keep.
        val nsn = national.removePrefix("0")

        var kind = KIND_UNKNOWN
        var prefix = if (cc != null) "+$cc" else ""

        val premiumPrefix = PREMIUM_INTL_PREFIXES.firstOrNull {
            intlDigits.startsWith(it)
        }
        // Toll-free ranges that are safe to call out: +1 800/888/877/866/
        // 855/844/833, UK 0800/0808, Germany 0800, France 080x.
        val tollFree = intlDigits.startsWith("1800") ||
            intlDigits.startsWith("1888") || intlDigits.startsWith("1877") ||
            intlDigits.startsWith("1866") || intlDigits.startsWith("1855") ||
            intlDigits.startsWith("1844") || intlDigits.startsWith("1833") ||
            intlDigits.startsWith("44800") || intlDigits.startsWith("44808") ||
            intlDigits.startsWith("49800") || intlDigits.startsWith("3380")

        when {
            premiumPrefix != null -> {
                kind = KIND_PREMIUM
                prefix = "+$premiumPrefix"
                reasons.add(REASON_PREMIUM); score += 55
            }
            tollFree -> kind = KIND_TOLLFREE
            cc != null && MOBILE_PREFIXES[cc]?.any { nsn.startsWith(it) } == true ->
                kind = KIND_MOBILE
            cc == "1" && nsn.length == 10 -> kind = KIND_UNKNOWN // NANP: no split
            cc != null && nsn.isNotEmpty() -> kind = KIND_UNKNOWN
        }

        if (intlDigits.length > 15 || (cc != null && nsn.length < 4)) {
            reasons.add(REASON_INVALID_LENGTH); score += 35
        }
        if (!knownContact) {
            // A foreign number the owner never saved. An unrecognised country
            // code is stranger than a recognised one.
            reasons.add(REASON_UNKNOWN_INTERNATIONAL)
            score += if (cc == null) 35 else 20
        }

        return finish(
            country = country, region = "", carrier = "", kind = kind,
            prefix = prefix, reasons = reasons, base = score,
            knownContact = knownContact, callCount = callCount,
            missedCount = missedCount, digitPattern = nsn
        )
    }

    /**
     * Shared tail: digit-pattern heuristics, call-history heuristics, the
     * known-contact cap and the 0..100 clamp.
     */
    private fun finish(
        country: String,
        region: String,
        carrier: String,
        kind: String,
        prefix: String,
        reasons: List<String>,
        base: Int,
        knownContact: Boolean,
        callCount: Int,
        missedCount: Int,
        digitPattern: String
    ): Info {
        val out = ArrayList(reasons)
        var score = base

        if (digitPattern.length >= 6) {
            if (hasRepeatedRun(digitPattern)) {
                out.add(REASON_REPEATED); score += 25
            }
            if (hasSequentialRun(digitPattern)) {
                out.add(REASON_SEQUENTIAL); score += 25
            }
        }

        if (!knownContact) {
            // Rang repeatedly, never once answered/talked: classic spam or
            // one-ring pattern. "Never answered" = every call was missed.
            if (missedCount >= 3 && missedCount >= callCount) {
                out.add(REASON_MANY_MISSED); score += 30
            } else if (missedCount >= 4 && missedCount * 2 >= callCount) {
                out.add(REASON_MANY_MISSED); score += 15
            }
            if (callCount >= 5) {
                out.add(REASON_FREQUENT_UNKNOWN); score += 25
            }
        }

        score = score.coerceIn(0, 100)
        if (knownContact) {
            // Saved contact: keep the factual reasons (premium, short, ...)
            // but never present them as a spam risk.
            score = minOf(score, 15)
            out.remove(REASON_UNKNOWN_INTERNATIONAL)
            out.remove(REASON_FREQUENT_UNKNOWN)
            out.remove(REASON_MANY_MISSED)
        }

        return Info(
            country = country,
            region = region,
            carrier = carrier,
            kind = kind,
            riskScore = score,
            riskReasons = out.distinct(),
            prefix = prefix
        )
    }

    /** A run of >=6 identical digits, or one digit dominating the number. */
    private fun hasRepeatedRun(digits: String): Boolean {
        var run = 1
        for (i in 1 until digits.length) {
            run = if (digits[i] == digits[i - 1]) run + 1 else 1
            if (run >= 6) return true
        }
        val dominant = digits.groupingBy { it }.eachCount().values.maxOrNull() ?: 0
        return digits.length >= 8 && dominant * 10 >= digits.length * 7
    }

    /**
     * An ascending/descending run (123456, 987654) covering at least half
     * the subscriber digits. Short runs occur in real numbers by chance;
     * half the number marching in order does not.
     */
    private fun hasSequentialRun(digits: String): Boolean {
        var best = 1
        var run = 1
        var dir = 0
        for (i in 1 until digits.length) {
            val step = digits[i] - digits[i - 1]
            if ((step == 1 && dir >= 0) || (step == -1 && dir <= 0)) {
                run++
                dir = step
            } else {
                run = if (step == 1 || step == -1) 2 else 1
                dir = if (step == 1 || step == -1) step else 0
            }
            if (run > best) best = run
        }
        return best >= 6 && best * 2 >= digits.length
    }
}
