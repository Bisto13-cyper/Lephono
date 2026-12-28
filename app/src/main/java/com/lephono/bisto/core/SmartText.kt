package com.lephono.bisto.core

/**
 * On-device "smart text" recognition: finds actionable spans (OTP codes,
 * phone numbers, links, tracking numbers, …) inside free text such as SMS
 * bodies and notes. Pure Kotlin, no Android, no network, deterministic.
 *
 * Contract guarantees:
 *  - the raw input is never altered; [SmartSpan.text] is always exactly
 *    `input.substring(span.start, span.end)`;
 *  - spans are sorted by start and never overlap;
 *  - [SmartSpan.normalized] is a canonical form for acting on the span
 *    (dialling, copying, opening). Arabic-Indic (٠-٩) and Extended
 *    Arabic-Indic (۰-۹) digits become ASCII there, never in [SmartSpan.text].
 *
 * Ambiguity is resolved by an explicit priority (see [SmartTextRecognizer]):
 * very specific shapes (USSD, e-mail, URL) beat context-gated ones (OTP,
 * tracking, technical codes), which beat loose heuristics (currency,
 * date/time, address). A bare 4–8 digit number is *not* an OTP: OTP
 * recognition requires a context word (EN/AR/DE) nearby, and promo/zip/
 * tracking/error "codes" are explicitly excluded from OTP.
 */
enum class SmartKind {
    OTP, PHONE, URL, EMAIL, TRACKING, DATE_TIME, CURRENCY, USSD, ADDRESS, TECH_CODE
}

data class SmartSpan(
    val kind: SmartKind,
    val start: Int,
    val end: Int,
    val text: String,
    val normalized: String = text,
)

object SmartTextRecognizer {

    /**
     * Recognizes spans of the [enabled] kinds in [text]. Kinds that are not
     * enabled produce no candidates, so e.g. with OTP disabled a verification
     * code may still surface as another kind if it genuinely matches one.
     */
    fun recognize(
        text: String,
        enabled: Set<SmartKind> = SmartKind.entries.toSet(),
    ): List<SmartSpan> {
        if (text.isEmpty() || enabled.isEmpty()) return emptyList()
        val candidates = mutableListOf<Cand>()
        collectUssd(text, candidates)
        collectEmail(text, candidates)
        collectUrl(text, candidates)
        collectOtp(text, candidates)
        collectTracking(text, candidates)
        collectTech(text, candidates)
        collectPhone(text, candidates)
        collectCurrency(text, candidates)
        collectDateTime(text, candidates)
        collectAddress(text, candidates)

        // Disambiguation: highest priority first, then longest span, then
        // earliest. Greedily accept whatever does not overlap an accepted
        // span; this is what makes e.g. a tracking-context number win over
        // the phone reading of the same digits.
        val accepted = mutableListOf<Cand>()
        val ordered = candidates
            .filter { it.kind in enabled }
            .sortedWith(
                compareByDescending<Cand> { PRIORITY.getValue(it.kind) }
                    .thenByDescending { it.end - it.start }
                    .thenBy { it.start }
            )
        for (cand in ordered) {
            if (accepted.none { cand.start < it.end && it.start < cand.end }) {
                accepted += cand
            }
        }
        return accepted
            .sortedBy { it.start }
            .map { SmartSpan(it.kind, it.start, it.end, text.substring(it.start, it.end), it.normalized) }
    }

    /**
     * Kinds a message bubble always recognizes, whatever the smart
     * settings say. Phone numbers and USSD codes are dial targets, like
     * links (which LinkifiedText has always highlighted regardless of
     * the smart master switch): with smart recognition off, or the
     * USSD kind toggled off / restored disabled, bubbles fell back to
     * the link-only path and codes were plain, untappable text — the
     * reported "Messages can't detect USSD" failure. The smart toggles
     * govern the remaining kinds.
     */
    val BUBBLE_ALWAYS_KINDS: Set<SmartKind> =
        setOf(SmartKind.PHONE, SmartKind.USSD)

    /** Effective kinds for a bubble given the user's smart settings. */
    fun bubbleKinds(enabled: Set<SmartKind>): Set<SmartKind> =
        enabled + BUBBLE_ALWAYS_KINDS

    /**
     * The span covering [offset] (start inclusive, end exclusive), or
     * null. Tap handling resolves through this instead of annotated
     * string ranges, whose empty-range lookup missed the first
     * character of a span.
     */
    fun spanAt(spans: List<SmartSpan>, offset: Int): SmartSpan? =
        spans.firstOrNull { offset >= it.start && offset < it.end }

    private val PRIORITY = mapOf(
        SmartKind.USSD to 100,
        SmartKind.EMAIL to 95,
        SmartKind.URL to 90,
        SmartKind.OTP to 85,
        SmartKind.TRACKING to 80,
        SmartKind.TECH_CODE to 75,
        SmartKind.PHONE to 70,
        SmartKind.CURRENCY to 60,
        SmartKind.DATE_TIME to 50,
        SmartKind.ADDRESS to 40,
    )

    private data class Cand(
        val kind: SmartKind,
        val start: Int,
        val end: Int,
        val normalized: String,
    )

    // ------------------------------------------------------------------
    // Shared helpers
    // ------------------------------------------------------------------

    /** One digit in ASCII, Arabic-Indic or Extended Arabic-Indic form. */
    private const val D = "[0-9\u0660-\u0669\u06F0-\u06F9\uFF10-\uFF19]"

    /** Not preceded by a letter/digit/underscore/@ (i.e. not mid-token). */
    private const val LB = "(?<![A-Za-z0-9\u0660-\u0669\u06F0-\u06F9\uFF10-\uFF19_@])"

    /** Not followed by a letter/digit/underscore. */
    private const val LA = "(?![A-Za-z0-9\u0660-\u0669\u06F0-\u06F9\uFF10-\uFF19_])"

    /** Arabic-Indic / Extended Arabic-Indic digits to ASCII; rest untouched. */
    private fun asciiDigits(s: String): String = buildString(s.length) {
        for (c in s) append(
            when (c) {
                in '\u0660'..'\u0669' -> '0' + (c - '\u0660')
                in '\u06F0'..'\u06F9' -> '0' + (c - '\u06F0')
                in '\uFF10'..'\uFF19' -> '0' + (c - '\uFF10')
                else -> c
            }
        )
    }

    private fun digitsOnly(s: String): String = asciiDigits(s).filter { it in '0'..'9' }

    private fun add(
        out: MutableList<Cand>, kind: SmartKind, start: Int, end: Int, normalized: String,
    ) {
        if (start < end) out += Cand(kind, start, end, normalized)
    }

    /**
     * Lower-cased context around a candidate, clipped at sentence
     * boundaries so a keyword from the previous sentence cannot bless a
     * number in the next one ("Enter the code. Order 123456 shipped.").
     */
    private fun context(text: String, start: Int, end: Int): Pair<String, String> {
        val terminators = charArrayOf('\n', '.', '!', '?', '؟', ';', '؛')
        var from = maxOf(0, start - 64)
        val beforeRaw = text.substring(from, start)
        val cut = beforeRaw.lastIndexOfAny(terminators)
        if (cut >= 0) from += cut + 1
        var to = minOf(text.length, end + 40)
        val afterRaw = text.substring(end, to)
        val cutAfter = afterRaw.indexOfAny(terminators)
        if (cutAfter >= 0) to = end + cutAfter
        return text.substring(from, start).lowercase() to text.substring(end, to).lowercase()
    }

    /**
     * Distance from the candidate to the nearest context keyword, or null.
     * Latin keywords match on word boundaries via [latin]; Arabic keywords
     * match as substrings (Arabic has no \b semantics here).
     */
    private fun keywordDistance(
        before: String, after: String, latin: Regex?, arabic: List<String>,
    ): Int? {
        var best: Int? = null
        fun consider(distance: Int) {
            if (best == null || distance < best!!) best = distance
        }
        if (latin != null) {
            for (m in latin.findAll(before)) consider(before.length - m.range.last - 1)
            for (m in latin.findAll(after)) consider(m.range.first)
        }
        for (word in arabic) {
            var i = before.lastIndexOf(word)
            if (i >= 0) consider(before.length - i - word.length)
            i = after.indexOf(word)
            if (i >= 0) consider(i)
        }
        return best
    }

    private fun hasKeyword(
        before: String, after: String, latin: Regex?, arabic: List<String>,
        maxDistance: Int = Int.MAX_VALUE,
    ): Boolean = keywordDistance(before, after, latin, arabic)?.let { it <= maxDistance } == true

    /**
     * True when a currency marker touches the candidate ("500 EGP",
     * "$500"): such a number is an amount, never an OTP/tracking/serial.
     */
    private fun currencyAdjacent(text: String, start: Int, end: Int): Boolean {
        val before = text.substring(maxOf(0, start - 6), start)
        val after = text.substring(end, minOf(text.length, end + 8))
        return CURRENCY_MARKER_BEFORE.containsMatchIn(before) ||
            CURRENCY_MARKER_AFTER.containsMatchIn(after)
    }

    private val CURRENCY_MARKER_BEFORE = Regex(
        """(?:[$€£¥₹₽₺]|EGP|USD|EUR|GBP|SAR|AED|KWD|QAR|OMR|BHD|JOD|LE|ج\.م|ر\.س|د\.إ)\s?$""",
        RegexOption.IGNORE_CASE,
    )
    private val CURRENCY_MARKER_AFTER = Regex(
        """^\s?(?:[$€£¥₹₽₺%]|EGP|USD|EUR|GBP|SAR|AED|KWD|QAR|OMR|BHD|JOD|LE|ج\.م|ر\.س|د\.إ|جنيه|ريال|درهم|دينار)(?![A-Za-z])""",
        RegexOption.IGNORE_CASE,
    )

    private fun luhnValid(digits: String): Boolean {
        var sum = 0
        var double = false
        for (i in digits.length - 1 downTo 0) {
            var d = digits[i] - '0'
            if (double) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
            double = !double
        }
        return digits.isNotEmpty() && sum % 10 == 0
    }

    // ------------------------------------------------------------------
    // USSD
    // ------------------------------------------------------------------

    // Batch D: carriers print codes spaced ("*100 *1#", "* 100 #") and
    // Arabic/fullwidth keyboards produce ＊١٠٠＃; both are the same code.
    // Phones.ussdCode is still the validator/normalizer, so a spaced or
    // fullwidth shape that is not a real code is dropped there.
    private const val STAR = "[*\uFF0A\u066D\u2217]"
    private const val HASH = "[#\uFF03]"
    private const val USSD_GAP =
        "[ \u00A0\u202F\u200B-\u200F\u202A-\u202E\u2066-\u2069\uFEFF]*"
    private val USSD_SHAPE = Regex(
        LB + """(?:${STAR}${HASH}${STAR}${HASH}${USSD_GAP}${D}+${USSD_GAP}${HASH}${STAR}${HASH}${STAR}|(?:${STAR}{1,2}|${HASH}{1,2}|${STAR}${HASH})${USSD_GAP}${D}+(?:${USSD_GAP}${STAR}${USSD_GAP}\+?${D}+)*${USSD_GAP}${HASH})""" + LA
    )

    private fun collectUssd(text: String, out: MutableList<Cand>) {
        for (m in USSD_SHAPE.findAll(text)) {
            // A spaced code right after a number is arithmetic
            // ("2 * 100 # items"), not USSD.
            if (m.value.any { it == ' ' || it == '\u00A0' || it == '\u202F' }) {
                val before = text.substring(0, m.range.first).trimEnd()
                if (before.lastOrNull()?.isDigit() == true) continue
            }
            // Reuse the dialer's own validator/normalizer so recognition and
            // dialling can never disagree about what a USSD code is.
            val normalized = Phones.ussdCode(m.value) ?: continue
            add(out, SmartKind.USSD, m.range.first, m.range.last + 1, normalized)
        }
    }

    // ------------------------------------------------------------------
    // E-mail / URL
    // ------------------------------------------------------------------

    private val EMAIL = Regex(
        """(?<![A-Za-z0-9._%+\-])[A-Za-z0-9._%+\-]+@[A-Za-z0-9\-]+(?:\.[A-Za-z0-9\-]+)*\.[A-Za-z]{2,}""" + LA
    )

    private fun collectEmail(text: String, out: MutableList<Cand>) {
        for (m in EMAIL.findAll(text)) {
            add(out, SmartKind.EMAIL, m.range.first, m.range.last + 1, m.value.lowercase())
        }
    }

    private val URL_SCHEME = Regex("""(?i)\b(?:https?|ftp)://[^\s<>"']+""")
    private val URL_WWW = Regex("""(?i)${LB}www\.[^\s<>"']+""")
    private val URL_BARE = Regex(
        LB + """(?:[A-Za-z0-9\-]+\.)+(?:com|net|org|io|eg|de|co|me|app|dev|info|biz|edu|gov|uk|ae|sa|qa|kw|om|bh|jo|lb|ma|tn|dz|ly|sd|ps|fr|it|es|nl|ch|at|be|se|no|dk|fi|pl|tr|ru|cn|jp|in|au|ca|us|tv|cc|xyz|site|online|store|tech)(?![A-Za-z])(?::${D}{2,5})?(?:[/?#][^\s<>"']*)?"""
    )

    /** Trims sentence punctuation glued to the end of a link. */
    private fun trimUrl(raw: String): String {
        var s = raw
        while (s.isNotEmpty() && s.last() in ".,;:!?…'\"»›") s = s.dropLast(1)
        // Drop an unmatched closing bracket, keep a balanced one (Wikipedia).
        while (s.endsWith(")") && s.count { it == ')' } > s.count { it == '(' }) s = s.dropLast(1)
        while (s.endsWith("]") && s.count { it == ']' } > s.count { it == '[' }) s = s.dropLast(1)
        return s
    }

    private fun normalizeUrl(raw: String): String? {
        val withScheme = if ("://" in raw) raw else "https://$raw"
        val schemeEnd = withScheme.indexOf("://") + 3
        val hostEnd = withScheme.indexOfAny(charArrayOf('/', '?', '#', ':'), schemeEnd)
            .let { if (it < 0) withScheme.length else it }
        val host = withScheme.substring(schemeEnd, hostEnd)
        if (host.isEmpty() || ('.' !in host && host != "localhost")) return null
        return withScheme.substring(0, schemeEnd).lowercase() +
            host.lowercase() + withScheme.substring(hostEnd)
    }

    private fun collectUrl(text: String, out: MutableList<Cand>) {
        for (regex in listOf(URL_SCHEME, URL_WWW, URL_BARE)) {
            for (m in regex.findAll(text)) {
                val trimmed = trimUrl(m.value)
                if (trimmed.length < 4) continue
                val normalized = normalizeUrl(asciiDigits(trimmed)) ?: continue
                add(out, SmartKind.URL, m.range.first, m.range.first + trimmed.length, normalized)
            }
        }
    }

    // ------------------------------------------------------------------
    // OTP — context-gated, 4–8 digits
    // ------------------------------------------------------------------

    private val OTP_SHAPE = Regex(
        LB + """(?<!${D}[./\-])(?:${D}{3}[ \-]${D}{3}|${D}{4}[ \-]${D}{4}|${D}{2}[ \-]${D}{2}[ \-]${D}{2}|${D}{4,8})(?![./\-]${D})""" + LA
    )

    private val OTP_CONTEXT_LATIN = Regex(
        """\b(?:otp|one[-\s]?time|verification|verify|passcode|passwort|bestätigungscode|verifizierungscode|sicherheitscode|einmalcode|prüfcode|zugangscode|authentifizierung|bestätigung|verifizierung|pin|tan|code|codes|2fa|mfa)\b"""
    )
    private val OTP_CONTEXT_ARABIC = listOf(
        "رمز", "كود", "التحقق", "تحقق", "التأكيد", "تأكيد", "الرقم السري",
        "كلمة المرور", "مرة واحدة", "رمز الدخول", "رقم التأكيد",
    )

    /** "Codes" that are not one-time passwords. */
    private val OTP_EXCLUSION_LATIN = Regex(
        """\b(?:promo|coupon|discount|zip|postal|area code|country code|barcode|qr|tracking|shipment|parcel|error|fehler|model|serial|sku|reference|ref|order|invoice|account|customer|member|booking|reservation|flight|gate|seat)\b"""
    )
    private val OTP_EXCLUSION_ARABIC = listOf(
        "خصم", "كوبون", "بريدي", "تتبع", "شحنة", "خطأ", "موديل", "التسلسلي",
        "طلب", "فاتورة", "حساب", "حجز",
    )

    private fun isDigitChar(c: Char): Boolean =
        c in '0'..'9' || c in '\u0660'..'\u0669' ||
            c in '\u06F0'..'\u06F9' || c in '\uFF10'..'\uFF19'

    private fun collectOtp(text: String, out: MutableList<Cand>) {
        for (m in OTP_SHAPE.findAll(text)) {
            val start = m.range.first
            val end = m.range.last + 1
            // Item 10 root cause: a fragment of a longer grouped number is
            // not an OTP. "Your code was sent to 010 1234 5678" used to
            // surface OTP "1234 5678" (priority above PHONE) and swallow
            // the phone number entirely. A digit group touching another
            // digit group across one space/dash belongs to that number.
            if (start >= 2 && text[start - 1] in " \u00A0\u202F-" &&
                isDigitChar(text[start - 2])
            ) continue
            if (end + 1 < text.length && text[end] in " \u00A0\u202F-" &&
                isDigitChar(text[end + 1])
            ) continue
            if (currencyAdjacent(text, start, end)) continue
            val (before, after) = context(text, start, end)
            if (hasKeyword(before, after, OTP_EXCLUSION_LATIN, OTP_EXCLUSION_ARABIC)) continue
            if (!hasKeyword(before, after, OTP_CONTEXT_LATIN, OTP_CONTEXT_ARABIC)) continue
            add(out, SmartKind.OTP, start, end, digitsOnly(m.value))
        }
    }

    // ------------------------------------------------------------------
    // Tracking
    // ------------------------------------------------------------------

    private val TRACKING_CONTEXT_LATIN = Regex(
        """\b(?:tracking|track|shipment|shipped|parcel|package|delivery|courier|waybill|awb|consignment|dhl|fedex|ups|aramex|usps|sendungsnummer|paketnummer|versand|lieferung|sendung|paket)\b"""
    )
    private val TRACKING_CONTEXT_ARABIC = listOf(
        "تتبع", "شحنة", "الشحنة", "بوليصة", "الشحن", "توصيل", "الطرد", "أرامكس", "البريد",
    )
    /** Explicit "this number is the tracking number" phrasing. */
    private val TRACKING_EXPLICIT_LATIN = Regex(
        """\b(?:tracking\s*(?:number|no\.?|code|id)|awb|waybill|sendungsnummer|paketnummer)\b"""
    )
    private val TRACKING_EXPLICIT_ARABIC = listOf("رقم التتبع", "رقم الشحنة", "رقم البوليصة")
    private val PHONE_CONTEXT_LATIN = Regex(
        """\b(?:call|phone|mobile|telephone|contact|telefon|anruf|handy)\b"""
    )
    private val PHONE_CONTEXT_ARABIC = listOf("اتصل", "هاتف", "رقم الهاتف", "جوال", "موبايل")

    private val TRACK_UPS = Regex(LB + """1Z(?:[ ]?[A-Za-z0-9]){16}""" + LA, RegexOption.IGNORE_CASE)
    private val TRACK_S10 = Regex(LB + """[A-Za-z]{2}${D}{9}[A-Za-z]{2}""" + LA)
    private val TRACK_AMAZON = Regex(LB + """TB[A-D]${D}{12}""" + LA, RegexOption.IGNORE_CASE)
    private val TRACK_DHL_JD = Regex(LB + """JD${D}{18}""" + LA, RegexOption.IGNORE_CASE)
    private val TRACK_USPS = Regex(LB + """${D}${D}(?:[ ]?${D}){18,20}""" + LA)
    private val TRACK_CARRIER = Regex(
        LB + """(?:DHL|FDX|ARAMEX)[:\- ]?[A-Za-z0-9]{8,20}""" + LA, RegexOption.IGNORE_CASE
    )
    private val TRACK_NUMERIC = Regex(LB + """${D}(?:[ \-]?${D}){7,21}""" + LA)
    private val TRACK_ALNUM = Regex(
        """(?<![A-Za-z0-9@./:_-])[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*""" + LA
    )

    /** UPU S10 check digit (weights 8,6,4,2,3,5,9,7). */
    private fun s10Valid(code: String): Boolean {
        val digits = digitsOnly(code)
        if (digits.length != 9) return false
        val weights = intArrayOf(8, 6, 4, 2, 3, 5, 9, 7)
        var sum = 0
        for (i in 0 until 8) sum += (digits[i] - '0') * weights[i]
        var check = 11 - (sum % 11)
        if (check == 10) check = 0
        if (check == 11) check = 5
        return check == digits[8] - '0'
    }

    private fun looksLikePhoneDigits(digits: String): Boolean =
        (digits.length == 11 && digits.startsWith("01")) ||
            (digits.length in 9..10 && digits.startsWith("0")) ||
            (digits.length in 11..13 && digits.startsWith("20"))

    private fun collectTracking(text: String, out: MutableList<Cand>) {
        fun known(m: MatchResult) = add(
            out, SmartKind.TRACKING, m.range.first, m.range.last + 1,
            asciiDigits(m.value).replace(" ", "").uppercase(),
        )
        for (m in TRACK_UPS.findAll(text)) known(m)
        for (m in TRACK_AMAZON.findAll(text)) known(m)
        for (m in TRACK_DHL_JD.findAll(text)) known(m)
        for (m in TRACK_CARRIER.findAll(text)) known(m)
        for (m in TRACK_USPS.findAll(text)) {
            val d = digitsOnly(m.value)
            if (d.length in 20..22 && d[0] == '9' && d[1] in "2345") known(m)
        }
        for (m in TRACK_S10.findAll(text)) {
            val (before, after) = context(text, m.range.first, m.range.last + 1)
            if (s10Valid(m.value) ||
                hasKeyword(before, after, TRACKING_CONTEXT_LATIN, TRACKING_CONTEXT_ARABIC)
            ) known(m)
        }

        // Context-gated numeric tracking numbers (FedEx/DHL/Aramex style).
        for (m in TRACK_NUMERIC.findAll(text)) {
            val start = m.range.first
            val end = m.range.last + 1
            val digits = digitsOnly(m.value)
            if (digits.length !in 8..22) continue
            if (isDateShaped(m.value)) continue
            if (currencyAdjacent(text, start, end)) continue
            val (before, after) = context(text, start, end)
            val trackingDistance = keywordDistance(
                before, after, TRACKING_CONTEXT_LATIN, TRACKING_CONTEXT_ARABIC
            ) ?: continue
            if (looksLikePhoneDigits(digits)) {
                // "Your parcel arrives tomorrow, call 010…" must stay a phone
                // number: a phone-shaped digit run only becomes tracking with
                // explicit phrasing, a very close keyword, and no nearer
                // phone-context word.
                val explicit = hasKeyword(
                    before, after, TRACKING_EXPLICIT_LATIN, TRACKING_EXPLICIT_ARABIC
                )
                val phoneDistance = keywordDistance(
                    before, after, PHONE_CONTEXT_LATIN, PHONE_CONTEXT_ARABIC
                )
                if (!explicit && trackingDistance > 15) continue
                if (phoneDistance != null && phoneDistance < trackingDistance && !explicit) continue
            } else if (trackingDistance > 40) {
                continue
            }
            add(out, SmartKind.TRACKING, start, end, digits)
        }

        // Context-gated alphanumeric tracking codes.
        for (m in TRACK_ALNUM.findAll(text)) {
            val token = m.value
            val compact = token.replace("-", "")
            if (compact.length !in 8..30) continue
            if (compact.none { it.isLetter() } || compact.none { it.isDigit() }) continue
            if (compact.count { it.isUpperCase() } < 2 && compact.count { it.isDigit() } < 4) continue
            val (before, after) = context(text, m.range.first, m.range.last + 1)
            if (!hasKeyword(before, after, TRACKING_CONTEXT_LATIN, TRACKING_CONTEXT_ARABIC, 40)) continue
            add(
                out, SmartKind.TRACKING, m.range.first, m.range.last + 1,
                asciiDigits(token).uppercase(),
            )
        }
    }

    /** yyyy-mm-dd / dd-mm-yyyy shapes are dates, not tracking numbers. */
    private fun isDateShaped(raw: String): Boolean {
        val parts = asciiDigits(raw).split('-', ' ', '/', '.').filter { it.isNotEmpty() }
        if (parts.size != 3) return false
        return (parts[0].length == 4 && parts[1].length <= 2 && parts[2].length <= 2) ||
            (parts[0].length <= 2 && parts[1].length <= 2 && parts[2].length == 4)
    }

    // ------------------------------------------------------------------
    // Technical codes
    // ------------------------------------------------------------------

    private val TECH_UUID = Regex(
        LB + """[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}""" + LA
    )
    private val TECH_MAC = Regex(
        LB + """(?:[0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}""" + LA
    )
    private val TECH_IPV4 = Regex(LB + """${D}{1,3}(?:\.${D}{1,3}){3}""" + LA)
    private val TECH_IPV6 = Regex(
        LB + """(?:(?:[0-9A-Fa-f]{1,4}:){7}[0-9A-Fa-f]{1,4}|(?:[0-9A-Fa-f]{1,4}:){1,7}:(?:[0-9A-Fa-f]{1,4}(?::[0-9A-Fa-f]{1,4})*)?|::(?:[0-9A-Fa-f]{1,4}(?::[0-9A-Fa-f]{1,4})*)?)""" + LA
    )
    private val TECH_IBAN = Regex(
        LB + """[A-Za-z]{2}${D}{2}(?:[ ]?[A-Za-z0-9]{4}){2,7}(?:[ ]?[A-Za-z0-9]{1,3})?""" + LA
    )
    private val TECH_IMEI = Regex(
        LB + """(?:${D}{2}-${D}{6}-${D}{6}-${D}|${D}{15})""" + LA
    )
    private val TECH_ICCID = Regex(LB + """${D}${D}${D}{17,18}""" + LA)
    private val TECH_VERSION = Regex(
        LB + """[vV]${D}+(?:\.${D}+){1,3}(?:-[A-Za-z0-9]+(?:\.[A-Za-z0-9]+)*)?""" + LA
    )
    private val TECH_ERROR = Regex(
        LB + """(?:ERR|ERROR)[\-_ ]?${D}{2,6}""" + LA, RegexOption.IGNORE_CASE
    )
    private val TECH_HEX = Regex(LB + """0[xX][0-9A-Fa-f]{2,}""" + LA)
    private val TECH_COLOR = Regex("""#[0-9A-Fa-f]{6}""" + LA)
    private val TECH_TOKEN = Regex(
        """(?<![A-Za-z0-9@./:_-])[A-Za-z0-9]+(?:[-_/][A-Za-z0-9]+)*""" + LA
    )
    private val TECH_NUMERIC = Regex(LB + """${D}(?:[ \-]?${D}){3,21}""" + LA)

    private val TECH_CONTEXT_LATIN = Regex(
        """\b(?:serial|model|sku|part\s*(?:number|no\.?)|barcode|ean|upc|imei|imsi|iccid|promo|coupon|discount|error|fehlercode|seriennummer|modellnummer|artikelnummer|version|firmware|color|colour|farbe)\b"""
    )
    private val TECH_CONTEXT_ARABIC = listOf(
        "التسلسلي", "موديل", "الموديل", "باركود", "الباركود", "كوبون", "خصم",
        "خطأ", "الإصدار", "لون", "اللون",
    )
    private val PROMO_CONTEXT_LATIN = Regex("""\b(?:promo|coupon|discount)\b""")
    private val PROMO_CONTEXT_ARABIC = listOf("كوبون", "خصم")
    private val COLOR_CONTEXT_LATIN = Regex("""\b(?:color|colour|farbe)\b""")
    private val COLOR_CONTEXT_ARABIC = listOf("لون", "اللون")
    private val IMEI_CONTEXT_LATIN = Regex("""\b(?:imei|imsi)\b""")
    private val BARCODE_CONTEXT_LATIN = Regex("""\b(?:barcode|ean|upc)\b""")
    private val BARCODE_CONTEXT_ARABIC = listOf("باركود", "الباركود")

    private fun ibanValid(compact: String): Boolean {
        if (compact.length !in 15..34) return false
        val rearranged = compact.drop(4) + compact.take(4)
        var remainder = 0
        for (c in rearranged) {
            val value = when {
                c in '0'..'9' -> c - '0'
                c in 'A'..'Z' -> c - 'A' + 10
                else -> return false
            }
            remainder = if (value < 10) (remainder * 10 + value) % 97
            else (remainder * 100 + value) % 97
        }
        return remainder == 1
    }

    /** Labels that genuinely name a technical code (not promo/discount). */
    private val TECH_EXPLICIT_LATIN = Regex(
        """\b(?:serial|model|sku|barcode|ean|upc|imei|imsi|iccid|part\s*(?:number|no\.?)|seriennummer|modellnummer|artikelnummer)\b"""
    )
    private val TECH_EXPLICIT_ARABIC = listOf(
        "التسلسلي", "موديل", "الموديل", "باركود", "الباركود",
    )

    private fun collectTech(text: String, out: MutableList<Cand>) {
        fun plain(m: MatchResult, normalized: String) =
            add(out, SmartKind.TECH_CODE, m.range.first, m.range.last + 1, normalized)

        for (m in TECH_UUID.findAll(text)) plain(m, m.value.lowercase())
        for (m in TECH_MAC.findAll(text)) plain(m, m.value.replace('-', ':').uppercase())
        for (m in TECH_IPV4.findAll(text)) {
            val octets = asciiDigits(m.value).split('.')
            if (octets.all { it.toIntOrNull()?.let { v -> v in 0..255 } == true }) {
                plain(m, octets.joinToString(".") { it.toInt().toString() })
            }
        }
        for (m in TECH_IPV6.findAll(text)) {
            // Require "::" compression or a full 8 groups, so clock times
            // like 12:30:45 are never read as IPv6.
            val groups = m.value.split(':').count { it.isNotEmpty() }
            if ("::" in m.value || groups == 8) plain(m, m.value.lowercase())
        }
        for (m in TECH_IBAN.findAll(text)) {
            val compact = asciiDigits(m.value).replace(" ", "").uppercase()
            if (ibanValid(compact)) plain(m, compact)
        }
        for (m in TECH_IMEI.findAll(text)) {
            val digits = digitsOnly(m.value)
            val (before, after) = context(text, m.range.first, m.range.last + 1)
            if (luhnValid(digits) || hasKeyword(before, after, IMEI_CONTEXT_LATIN, emptyList())) {
                plain(m, digits)
            }
        }
        for (m in TECH_ICCID.findAll(text)) {
            val digits = digitsOnly(m.value)
            if (!digits.startsWith("89")) continue
            val (before, after) = context(text, m.range.first, m.range.last + 1)
            if (luhnValid(digits) ||
                hasKeyword(before, after, Regex("""\b(?:iccid|sim)\b"""), emptyList())
            ) plain(m, digits)
        }
        for (m in TECH_VERSION.findAll(text)) plain(m, asciiDigits(m.value).lowercase())
        for (m in TECH_ERROR.findAll(text)) {
            plain(m, asciiDigits(m.value).replace(" ", "-").replace('_', '-').uppercase())
        }
        for (m in TECH_HEX.findAll(text)) plain(m, "0x" + m.value.drop(2).lowercase())
        for (m in TECH_COLOR.findAll(text)) {
            val (before, after) = context(text, m.range.first, m.range.last + 1)
            if (hasKeyword(before, after, COLOR_CONTEXT_LATIN, COLOR_CONTEXT_ARABIC, 24)) {
                plain(m, m.value.uppercase())
            }
        }

        // Context-gated tokens: serial/model/SKU/promo/error codes, and
        // alphanumeric verification codes (OTP itself is digits-only).
        for (m in TECH_TOKEN.findAll(text)) {
            val token = m.value
            if (token.length !in 5..32) continue
            if (isDateShaped(token)) continue
            val (before, after) = context(text, m.range.first, m.range.last + 1)
            val techContext = hasKeyword(before, after, TECH_CONTEXT_LATIN, TECH_CONTEXT_ARABIC, 32)
            val codeContext = hasKeyword(before, after, OTP_CONTEXT_LATIN, OTP_CONTEXT_ARABIC, 32)
            if (!techContext && !codeContext) continue
            val hasDigit = token.any { it.isDigit() }
            val promo = hasKeyword(before, after, PROMO_CONTEXT_LATIN, PROMO_CONTEXT_ARABIC, 32)
            if (!hasDigit && !(promo && token.all { it.isUpperCase() || it == '-' })) continue
            if (token.all { it.isDigit() }) continue // numeric handled below / by OTP
            plain(m, asciiDigits(token).uppercase())
        }

        // Context-gated pure-numeric codes: serial numbers, barcodes.
        for (m in TECH_NUMERIC.findAll(text)) {
            val start = m.range.first
            val end = m.range.last + 1
            val digits = digitsOnly(m.value)
            if (digits.length !in 4..22) continue
            if (isDateShaped(m.value)) continue
            if (currencyAdjacent(text, start, end)) continue
            val (before, after) = context(text, start, end)
            val barcode = hasKeyword(before, after, BARCODE_CONTEXT_LATIN, BARCODE_CONTEXT_ARABIC, 32)
            val tech = hasKeyword(before, after, TECH_CONTEXT_LATIN, TECH_CONTEXT_ARABIC, 32)
            if (!barcode && !tech) continue
            if (barcode && digits.length !in 8..14) continue
            // Item 10 root cause: a phone-shaped digit run near a promo /
            // discount word ("خصم 50% اتصل 010…", carrier offers) was
            // reclassified TECH_CODE (priority above PHONE), so the number
            // lost its underline and its Call action. Only an explicit
            // technical label right before the digits may claim a
            // phone-shaped run ("Serial number: 010…", "الموديل 010…").
            if (looksLikePhoneDigits(digits)) {
                val labelDistance = keywordDistance(
                    before, "", TECH_EXPLICIT_LATIN, TECH_EXPLICIT_ARABIC
                )
                if (labelDistance == null || labelDistance > 18) continue
                val phoneDistance = keywordDistance(
                    before, after, PHONE_CONTEXT_LATIN, PHONE_CONTEXT_ARABIC
                )
                if (phoneDistance != null && phoneDistance < labelDistance) continue
            }
            add(out, SmartKind.TECH_CODE, start, end, digits)
        }
    }

    // ------------------------------------------------------------------
    // Phone
    // ------------------------------------------------------------------

    private val PHONE_INTL_PLUS = Regex("""(?<![A-Za-z0-9\u0660-\u0669\u06F0-\u06F9\uFF10-\uFF19])[+\uFF0B]${D}(?:[ .()\-/\u00A0\u202F]*${D}){6,14}""" + LA)
    /** "(+20) 101 234 5678" — country code in parentheses. */
    private val PHONE_INTL_PAREN_CC = Regex(
        """(?<![A-Za-z0-9])\([+\uFF0B]${D}{1,3}\)[ .\-/\u00A0\u202F]?${D}(?:[ .()\-/\u00A0\u202F]*${D}){5,13}""" + LA
    )
    private val PHONE_INTL_00 = Regex(LB + """${D}${D}${D}(?:[ .\-/\u00A0\u202F]*${D}){6,14}""" + LA)
    private val PHONE_EG_MOBILE = Regex(LB + """${D}${D}${D}(?:[ .\-/\u00A0\u202F]?${D}){8}""" + LA)
    private val PHONE_EG_MOBILE_PAREN = Regex("""(?<![A-Za-z0-9])\(${D}${D}${D}\)[ .\-/\u00A0\u202F]?${D}{4}[ .\-/\u00A0\u202F]?${D}{4}""" + LA)
    private val PHONE_EG_20 = Regex(LB + """${D}${D}[ .\-/\u00A0\u202F]${D}${D}(?:[ .\-/\u00A0\u202F]?${D}){8}""" + LA)
    private val PHONE_EG_LANDLINE = Regex(
        LB + """${D}(?:[ .\-/\u00A0\u202F]?${D}){8,9}""" + LA
    )
    private val EG_AREA_CODES = setOf(
        "02", "03", "040", "045", "046", "047", "048", "050", "055", "057",
        "062", "064", "065", "066", "068", "069", "082", "084", "086", "088",
        "092", "093", "095", "096", "097",
    )
    private val PHONE_GENERIC_NATIONAL = Regex(
        LB + """${D}${D}{2,3}(?:[ /\-]${D}{3,4}){2}""" + LA
    )
    private val PHONE_GENERIC_LONG = Regex(LB + """${D}${D}{2,3}[ /\-]${D}{6,8}""" + LA)
    private val PHONE_US = Regex(
        """(?<![A-Za-z0-9\u0660-\u0669\u06F0-\u06F9\uFF10-\uFF19])(?:\(${D}{3}\)[ .\-/\u00A0\u202F]?|${D}{3}[.\-])${D}{3}[.\-]${D}{4}""" + LA
    )

    // "Order number: 010…" / "رقم الطلب …" — an explicit order/invoice/
    // account label right before the digits means they are that label's
    // number, not a phone, unless a call/phone word is nearer still
    // ("your order arrives today, call 010…").
    private val ORDER_CONTEXT_LATIN = Regex(
        """\b(?:order|invoice|account|customer|booking|reservation|reference|ref|ticket|shipment|tracking)\s*(?:number|no\.?|id|code)?\s*[:#]?\s*$"""
    )
    private val ORDER_CONTEXT_ARABIC = listOf(
        "رقم الطلب", "رقم الفاتورة", "رقم الحساب", "رقم الحجز", "رقم الشحنة",
        "رقم التتبع", "طلب رقم", "فاتورة رقم",
    )
    private val HOTLINE_CONTEXT_LATIN = Regex(
        """\b(?:hotline|helpline|call|phone|customer\s+(?:service|support)|support|inquiries|enquiries|contact\s+us|call\s+us|kundenservice|kundenhotline|servicenummer)\b"""
    )
    private val HOTLINE_CONTEXT_ARABIC = listOf(
        "الخط الساخن", "خط ساخن", "اتصل", "خدمة العملاء", "للاستفسار",
        "الاستفسار", "للتواصل", "تواصل معنا", "الدعم الفني", "مركز الاتصال",
        "خدمة الدعم", "للمساعدة",
    )
    private val PHONE_HOTLINE = Regex(LB + """${D}{4,6}""" + LA)
    private val PHONE_HOTLINE_GROUPED = Regex(
        LB + """${D}{2}[ .\-/\u00A0\u202F]${D}{3}""" + LA
    )
    /** Contiguous national numbers classified by prefix in collectPhone. */
    private val PHONE_CONTIGUOUS = Regex(LB + """${D}{10,12}""" + LA)

    private fun collectPhone(text: String, out: MutableList<Cand>) {
        fun phone(m: MatchResult, normalized: String) {
            val start = m.range.first
            val end = m.range.last + 1
            if (isDateShaped(m.value)) return
            val (before, after) = context(text, start, end)
            val orderDistance = keywordDistance(
                before, after, ORDER_CONTEXT_LATIN, ORDER_CONTEXT_ARABIC
            )
            if (orderDistance != null && orderDistance <= 4) {
                val phoneDistance = keywordDistance(
                    before, after, PHONE_CONTEXT_LATIN, PHONE_CONTEXT_ARABIC
                )
                if (phoneDistance == null || phoneDistance > orderDistance) return
            }
            add(out, SmartKind.PHONE, start, end, normalized)
        }

        for (m in PHONE_INTL_PAREN_CC.findAll(text)) {
            val digits = digitsOnly(m.value)
            if (digits.length in 7..15 && !digits.startsWith("0")) phone(m, "+$digits")
        }

        for (m in PHONE_INTL_PLUS.findAll(text)) {
            val digits = digitsOnly(m.value)
            if (digits.length !in 7..15 || digits.startsWith("0")) continue
            if (".." in m.value || "--" in m.value || "()" in m.value) continue
            if (m.value.count { it == '(' } != m.value.count { it == ')' }) continue
            // "+20 (0)101 234 5678": the parenthesised trunk 0 is not
            // dialled internationally; drop it for EG-shaped numbers.
            val effective = if (digits.length == 13 && digits.startsWith("2001") &&
                digits[4] in "0125"
            ) {
                "20" + digits.drop(3)
            } else {
                digits
            }
            phone(m, "+$effective")
        }
        for (m in PHONE_INTL_00.findAll(text)) {
            val digits = digitsOnly(m.value)
            if (digits.length !in 9..17 || !digits.startsWith("00") || digits[2] == '0') continue
            phone(m, "+" + digits.drop(2))
        }
        for (m in PHONE_EG_MOBILE.findAll(text)) {
            val digits = digitsOnly(m.value)
            if (digits.length == 11 && digits.startsWith("01") && digits[2] in "0125") {
                phone(m, "+20" + digits.drop(1))
            }
        }
        for (m in PHONE_EG_MOBILE_PAREN.findAll(text)) {
            val digits = digitsOnly(m.value)
            if (digits.length == 11 && digits.startsWith("01") && digits[2] in "0125") {
                phone(m, "+20" + digits.drop(1))
            }
        }
        for (m in PHONE_EG_20.findAll(text)) {
            val digits = digitsOnly(m.value)
            if (digits.length == 12 && digits.startsWith("201") && digits[3] in "0125") phone(m, "+$digits")
        }
        for (m in PHONE_EG_LANDLINE.findAll(text)) {
            val digits = digitsOnly(m.value)
            val area = EG_AREA_CODES.firstOrNull { digits.startsWith(it) }
            val ok = when (area) {
                null -> false
                "02" -> digits.length == 10
                "03" -> digits.length == 9
                else -> digits.length in 9..10
            }
            if (ok) phone(m, "+20" + digits.drop(1))
        }
        for (m in PHONE_GENERIC_NATIONAL.findAll(text)) {
            val digits = digitsOnly(m.value)
            if (digits.length in 9..12 && digits.startsWith("0")) phone(m, digits)
        }
        for (m in PHONE_GENERIC_LONG.findAll(text)) {
            val digits = digitsOnly(m.value)
            if (digits.length in 10..12 && digits.startsWith("0")) phone(m, digits)
        }
        for (m in PHONE_US.findAll(text)) {
            val digits = digitsOnly(m.value)
            if (digits.length != 10) continue
            if (digits[0] !in '2'..'9') continue
            phone(m, "+1$digits")
        }
        // Contiguous national numbers whose prefix is specific enough to
        // stand alone (item 10): German mobiles/service numbers and
        // 05x mobiles (Saudi/UAE style) written without separators, plus
        // Egypt's country code without '+' or separators. Normalized
        // keeps the national form where no country is certain, so dialling
        // behaves exactly as typing the number. The order/invoice label
        // guard in phone() still suppresses labelled look-alikes, and an
        // Egyptian-landline reading of the same span (added above) wins
        // the tie for 050/055/057… area codes.
        for (m in PHONE_CONTIGUOUS.findAll(text)) {
            val digits = digitsOnly(m.value)
            val normalized = when {
                digits.length == 12 && digits.startsWith("201") &&
                    digits[3] in "0125" -> "+$digits"
                digits.length == 11 && digits.take(3) in
                    setOf("015", "016", "017") -> digits
                digits.length in 10..11 && digits.startsWith("0800") -> digits
                digits.length == 11 && digits.startsWith("0180") -> digits
                digits.length == 10 && digits.startsWith("05") -> digits
                else -> continue
            }
            phone(m, normalized)
        }
        // Short hotlines (EG 19xxx/16xxx style) only with explicit
        // hotline/call context nearby — a bare 5-digit run is far more
        // often a price, a year fragment or a code.
        for (m in PHONE_HOTLINE.findAll(text) + PHONE_HOTLINE_GROUPED.findAll(text)) {
            val digits = digitsOnly(m.value)
            if (digits.length !in 4..6 || digits[0] != '1') continue
            val (before, after) = context(text, m.range.first, m.range.last + 1)
            // The label precedes the number ("hotline 19999"). Context
            // after it must not count: "code 123456, call 010…" would
            // otherwise turn the code into a hotline.
            val hotlineDistance = keywordDistance(
                before, "", HOTLINE_CONTEXT_LATIN, HOTLINE_CONTEXT_ARABIC
            )
            if (hotlineDistance == null || hotlineDistance > 24) continue
            // An OTP/order label nearer than the hotline word wins — but
            // only nearer: "customer" is an exclusion word, yet in
            // "Customer service: 19999" the hotline phrase ends closer
            // to the digits and must not be vetoed by its own first word.
            val exclusionDistance = keywordDistance(
                before, after, OTP_EXCLUSION_LATIN, OTP_EXCLUSION_ARABIC
            )
            if (exclusionDistance != null && exclusionDistance <= 16 &&
                exclusionDistance < hotlineDistance
            ) {
                continue
            }
            phone(m, digits)
        }
    }

    // ------------------------------------------------------------------
    // Currency
    // ------------------------------------------------------------------

    private const val AMOUNT =
        "(?:[0-9\\u0660-\\u0669\\u06F0-\\u06F9]{1,3}(?:[.,\\u066C\\u00A0 ][0-9\\u0660-\\u0669\\u06F0-\\u06F9]{3})+(?:[.,\\u066B][0-9\\u0660-\\u0669\\u06F0-\\u06F9]{1,2})?" +
            "|[0-9\\u0660-\\u0669\\u06F0-\\u06F9]+(?:[.,\\u066B][0-9\\u0660-\\u0669\\u06F0-\\u06F9]{1,2})?)"

    private const val CODES =
        "EGP|USD|EUR|GBP|SAR|AED|KWD|QAR|OMR|BHD|JOD|LYD|TND|MAD|DZD|CHF|JPY|CNY|INR|TRY|LE"
    private const val SYMBOLS = "[$€£¥₹₽₺]"
    private const val ARABIC_SYMBOLS = "ج\\.م\\.?|ر\\.س\\.?|د\\.إ\\.?|د\\.ك\\.?|ر\\.ق\\.?|د\\.ب\\.?|ر\\.ع\\.?|ل\\.ل\\.?"
    private const val CURRENCY_WORDS =
        "جنيهات|جنيه|ريالات|ريال|دراهم|درهم|دنانير|دينار|dollars?|euros?|pounds?|Euro|Dollar|Pfund"

    private val CURRENCY_BEFORE = Regex(
        """(?<![A-Za-z0-9\u0660-\u0669\u06F0-\u06F9])(-)?\s?(?:(${SYMBOLS})|(?i:(${CODES}))|(${ARABIC_SYMBOLS})|(?i:(Euro|Dollar)))\s?(${AMOUNT})(?![0-9\u0660-\u0669\u06F0-\u06F9]|[.,\u066B][0-9\u0660-\u0669\u06F0-\u06F9])"""
    )
    private val CURRENCY_AFTER = Regex(
        """(?<![A-Za-z0-9\u0660-\u0669\u06F0-\u06F9.,\u066B])(-)?(${AMOUNT})\s?(?:(${SYMBOLS})|(?i:(${CODES}))(?![A-Za-z])|(${ARABIC_SYMBOLS})|(?i:(${CURRENCY_WORDS}))(?![A-Za-z]))"""
    )

    private val SYMBOL_TO_CODE = mapOf(
        "$" to "USD", "€" to "EUR", "£" to "GBP", "¥" to "JPY",
        "₹" to "INR", "₽" to "RUB", "₺" to "TRY",
    )
    private val ARABIC_SYMBOL_TO_CODE = mapOf(
        "ج.م" to "EGP", "ر.س" to "SAR", "د.إ" to "AED", "د.ك" to "KWD",
        "ر.ق" to "QAR", "د.ب" to "BHD", "ر.ع" to "OMR", "ل.ل" to "LBP",
    )
    private val WORD_TO_CODE = mapOf(
        "جنيه" to "EGP", "جنيهات" to "EGP", "ريال" to "SAR", "ريالات" to "SAR",
        "درهم" to "AED", "دراهم" to "AED", "دينار" to "KWD", "دنانير" to "KWD",
        "dollar" to "USD", "dollars" to "USD", "euro" to "EUR", "euros" to "EUR",
        "pound" to "GBP", "pounds" to "GBP", "pfund" to "GBP", "le" to "EGP",
    )

    /** Locales where "1.250" means one thousand two hundred fifty. */
    private val DOT_GROUPING_CODES = setOf(
        "EUR", "EGP", "SAR", "AED", "KWD", "QAR", "OMR", "BHD", "JOD", "CHF", "TRY",
    )

    private fun parseAmount(raw: String, code: String): String? {
        var s = asciiDigits(raw).replace(" ", "").replace("\u00A0", "")
            .replace("\u066C", "") // Arabic thousands separator ٬
            .replace("\u066B", ".") // Arabic decimal separator ٫
        val hasDot = '.' in s
        val hasComma = ',' in s
        s = when {
            hasDot && hasComma -> {
                val decimal = if (s.lastIndexOf('.') > s.lastIndexOf(',')) '.' else ','
                s.replace(if (decimal == '.') "," else ".", "").replace(decimal, '.')
            }
            hasComma -> if (Regex("""\d{1,3}(,\d{3})+""").matches(s)) s.replace(",", "")
            else s.replace(',', '.')
            hasDot -> if (code in DOT_GROUPING_CODES &&
                Regex("""\d{1,3}(\.\d{3})+""").matches(s)
            ) s.replace(".", "") else s
            else -> s
        }
        val parts = s.split('.')
        if (parts.size > 2) return null
        val intPart = parts[0].trimStart('0').ifEmpty { "0" }
        if (intPart.length > 12) return null
        val frac = if (parts.size == 2) parts[1].trimEnd('0') else ""
        return if (frac.isEmpty()) intPart else "$intPart.$frac"
    }

    private fun collectCurrency(text: String, out: MutableList<Cand>) {
        for (m in CURRENCY_BEFORE.findAll(text)) {
            val (minus, symbol, code, arabicSymbol, word, amount) = m.destructured
            val currency = SYMBOL_TO_CODE[symbol]
                ?: code.uppercase().takeIf { it.isNotEmpty() }?.let { WORD_TO_CODE[it.lowercase()] ?: it }
                ?: ARABIC_SYMBOL_TO_CODE[arabicSymbol.removeSuffix(".")]
                ?: WORD_TO_CODE[word.lowercase()]
                ?: continue
            val parsed = parseAmount(amount, currency) ?: continue
            add(
                out, SmartKind.CURRENCY, m.range.first, m.range.last + 1,
                (if (minus.isNotEmpty()) "-" else "") + "$parsed $currency",
            )
        }
        for (m in CURRENCY_AFTER.findAll(text)) {
            val (minus, amount, symbol, code, arabicSymbol, word) = m.destructured
            val currency = SYMBOL_TO_CODE[symbol]
                ?: code.uppercase().takeIf { it.isNotEmpty() }?.let { WORD_TO_CODE[it.lowercase()] ?: it }
                ?: ARABIC_SYMBOL_TO_CODE[arabicSymbol.removeSuffix(".")]
                ?: WORD_TO_CODE[word.lowercase()]
                ?: continue
            val parsed = parseAmount(amount, currency) ?: continue
            add(
                out, SmartKind.CURRENCY, m.range.first, m.range.last + 1,
                (if (minus.isNotEmpty()) "-" else "") + "$parsed $currency",
            )
        }
    }

    // ------------------------------------------------------------------
    // Date / time
    // ------------------------------------------------------------------

    private val MONTHS: Map<String, Int> = buildMap {
        val en = listOf(
            "january", "february", "march", "april", "may", "june", "july",
            "august", "september", "october", "november", "december",
        )
        val enShort = listOf(
            "jan", "feb", "mar", "apr", "may", "jun",
            "jul", "aug", "sep", "sept", "oct", "nov", "dec",
        )
        val de = listOf(
            "januar", "februar", "märz", "april", "mai", "juni", "juli",
            "august", "september", "oktober", "november", "dezember",
        )
        val deShort = listOf(
            "jan", "feb", "mär", "apr", "mai", "jun",
            "jul", "aug", "sep", "okt", "nov", "dez",
        )
        val ar = listOf(
            "يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو", "يوليو",
            "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر",
        )
        val arLevant = listOf(
            "كانون الثاني", "شباط", "آذار", "نيسان", "أيار", "حزيران", "تموز",
            "آب", "أيلول", "تشرين الأول", "تشرين الثاني", "كانون الأول",
        )
        en.forEachIndexed { i, name -> put(name, i + 1) }
        de.forEachIndexed { i, name -> put(name, i + 1) }
        ar.forEachIndexed { i, name -> put(name, i + 1) }
        arLevant.forEachIndexed { i, name -> put(name, i + 1) }
        enShort.forEachIndexed { i, name -> put(name, if (name == "sept") 9 else i + 1 - if (i > 8) 1 else 0) }
        deShort.forEachIndexed { i, name -> put(name, i + 1) }
    }

    private val MONTH_PATTERN: String =
        MONTHS.keys.sortedByDescending { it.length }
            .joinToString("|") { Regex.escape(it) }

    private val WEEKDAY_PATTERN =
        "Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|Sunday|" +
            "Montag|Dienstag|Mittwoch|Donnerstag|Freitag|Samstag|Sonnabend|Sonntag|" +
            "الاثنين|الثلاثاء|الأربعاء|الخميس|الجمعة|السبت|الأحد"

    private val DATE_ISO = Regex(
        LB + """(${D}{4})-(${D}{2})-(${D}{2})(?:[T ](${D}{2}):(${D}{2})(?::(${D}{2}))?(?:Z|[+-]${D}{2}:?${D}{2})?)?""" + LA
    )
    private val DATE_DMY = Regex(
        LB + """(?:(?i:${WEEKDAY_PATTERN}),?\s+)?(${D}{1,2})([./\-])(${D}{1,2})\2(${D}{2,4})""" + LA
    )
    private val DATE_YMD = Regex(
        LB + """(${D}{4})([./])(${D}{1,2})\2(${D}{1,2})""" + LA
    )
    private val DATE_MONTH_NAME = Regex(
        LB + """(?:(?i:${WEEKDAY_PATTERN}),?\s+)?(?:(${D}{1,2})\.?\s+(?i:(${MONTH_PATTERN}))\.?(?:\s+,?\s*(${D}{4}))?|(?i:(${MONTH_PATTERN}))\.?\s+(${D}{1,2})(?:st|nd|rd|th)?(?:\s*,?\s*(${D}{4}))?|(?i:(${MONTH_PATTERN}))\.?\s+(${D}{4}))""" + LA
    )
    private val TIME_COLON = Regex(
        LB + """(?:الساعة\s+|الساعه\s+)?(${D}{1,2}):(${D}{2})(?::(${D}{2}))?(?:\s?(?i:(am|pm))|\s+(صباحًا|صباحا|مساءً|مساء|ظهرًا|عصرًا|ليلًا)|\s([صم])(?![\u0621-\u064A])|\s+Uhr)?""" + LA
    )
    private val TIME_GERMAN = Regex(LB + """(${D}{1,2})\.(${D}{2})\s+Uhr""" + LA)
    private val TIME_HOUR = Regex(
        LB + """(?:(${D}{1,2})\s?(?i:(am|pm))(?![A-Za-z])|(${D}{1,2})\s+Uhr|(${D}{1,2})\s+(صباحًا|صباحا|مساءً|مساء|ظهرًا|عصرًا|ليلًا)|الساعة\s+(${D}{1,2})(?:\s+(صباحًا|صباحا|مساءً|مساء|ظهرًا|عصرًا|ليلًا))?)""" + LA
    )

    private fun daysInMonth(year: Int, month: Int): Int = when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if ((year % 4 == 0 && year % 100 != 0) || year % 400 == 0) 29 else 28
        else -> 0
    }

    private fun validDate(year: Int?, month: Int, day: Int): Boolean {
        if (month !in 1..12) return false
        val y = year ?: 2024 // leap year, so 29 Feb without a year is allowed
        if (year != null && year !in 1900..2100) return false
        return day in 1..daysInMonth(y, month)
    }

    private fun normalizeDate(year: Int?, month: Int, day: Int): String =
        if (year != null) "%04d-%02d-%02d".format(year, month, day)
        else "%02d-%02d".format(month, day)

    private fun normalizeTime(hour: Int, minute: Int, second: Int?, marker: String?): String? {
        if (minute !in 0..59 || (second != null && second !in 0..59)) return null
        var h = hour
        val m = marker?.lowercase()
        val pmMarkers = setOf("pm", "مساءً", "مساء", "عصرًا", "ليلًا", "ظهرًا", "م")
        val amMarkers = setOf("am", "صباحًا", "صباحا", "ص")
        when {
            m in pmMarkers -> {
                if (h !in 1..12) return null
                if (h != 12) h += 12
            }
            m in amMarkers -> {
                if (h !in 1..12) return null
                if (h == 12) h = 0
            }
            else -> {
                if (h == 24 && minute == 0 && (second == null || second == 0)) h = 0
                else if (h !in 0..23) return null
            }
        }
        return if (second != null) "%02d:%02d:%02d".format(h, minute, second)
        else "%02d:%02d".format(h, minute)
    }

    private fun intOf(s: String): Int = digitsOnly(s).toInt()

    private fun collectDateTime(text: String, out: MutableList<Cand>) {
        val dates = mutableListOf<Cand>()
        val times = mutableListOf<Cand>()

        for (m in DATE_ISO.findAll(text)) {
            val (y, mo, d, hh, mm, ss) = m.destructured
            val year = intOf(y); val month = intOf(mo); val day = intOf(d)
            if (!validDate(year, month, day)) continue
            var normalized = normalizeDate(year, month, day)
            if (hh.isNotEmpty()) {
                val time = normalizeTime(
                    intOf(hh), intOf(mm), ss.takeIf { it.isNotEmpty() }?.let { intOf(it) }, null,
                ) ?: continue
                normalized += "T$time"
            }
            dates += Cand(SmartKind.DATE_TIME, m.range.first, m.range.last + 1, normalized)
        }
        for (m in DATE_DMY.findAll(text)) {
            val (d, _, mo, y) = m.destructured
            var year = intOf(y)
            if (digitsOnly(y).length == 2) year += if (year <= 69) 2000 else 1900
            val month = intOf(mo); val day = intOf(d)
            if (!validDate(year, month, day)) continue
            dates += Cand(
                SmartKind.DATE_TIME, m.range.first, m.range.last + 1,
                normalizeDate(year, month, day),
            )
        }
        for (m in DATE_YMD.findAll(text)) {
            val (y, _, mo, d) = m.destructured
            val year = intOf(y); val month = intOf(mo); val day = intOf(d)
            if (!validDate(year, month, day)) continue
            dates += Cand(
                SmartKind.DATE_TIME, m.range.first, m.range.last + 1,
                normalizeDate(year, month, day),
            )
        }
        for (m in DATE_MONTH_NAME.findAll(text)) {
            val g = m.groupValues
            // Alternatives: 1=day 2=month 3=year | 4=month 5=day 6=year | 7=month 8=year
            val normalized: String = when {
                g[2].isNotEmpty() -> {
                    val month = MONTHS[g[2].lowercase()] ?: continue
                    val day = intOf(g[1])
                    val year = g[3].takeIf { it.isNotEmpty() }?.let { intOf(it) }
                    if (!validDate(year, month, day)) continue
                    normalizeDate(year, month, day)
                }
                g[4].isNotEmpty() -> {
                    val month = MONTHS[g[4].lowercase()] ?: continue
                    val day = intOf(g[5])
                    val year = g[6].takeIf { it.isNotEmpty() }?.let { intOf(it) }
                    if (!validDate(year, month, day)) continue
                    normalizeDate(year, month, day)
                }
                g[7].isNotEmpty() -> {
                    val month = MONTHS[g[7].lowercase()] ?: continue
                    val year = intOf(g[8])
                    if (year !in 1900..2100) continue
                    "%04d-%02d".format(year, month)
                }
                else -> continue
            }
            dates += Cand(SmartKind.DATE_TIME, m.range.first, m.range.last + 1, normalized)
        }

        for (m in TIME_COLON.findAll(text)) {
            val g = m.groupValues
            val marker = listOf(g[4], g[5], g[6]).firstOrNull { it.isNotEmpty() }
            val normalized = normalizeTime(
                intOf(g[1]), intOf(g[2]),
                g[3].takeIf { it.isNotEmpty() }?.let { intOf(it) }, marker,
            ) ?: continue
            times += Cand(SmartKind.DATE_TIME, m.range.first, m.range.last + 1, normalized)
        }
        for (m in TIME_GERMAN.findAll(text)) {
            val normalized = normalizeTime(intOf(m.groupValues[1]), intOf(m.groupValues[2]), null, null)
                ?: continue
            times += Cand(SmartKind.DATE_TIME, m.range.first, m.range.last + 1, normalized)
        }
        for (m in TIME_HOUR.findAll(text)) {
            val g = m.groupValues
            val normalized = when {
                g[1].isNotEmpty() -> normalizeTime(intOf(g[1]), 0, null, g[2])
                g[3].isNotEmpty() -> normalizeTime(intOf(g[3]), 0, null, null)
                g[4].isNotEmpty() -> normalizeTime(intOf(g[4]), 0, null, g[5])
                g[6].isNotEmpty() -> normalizeTime(
                    intOf(g[6]), 0, null, g[7].takeIf { it.isNotEmpty() },
                )
                else -> null
            } ?: continue
            times += Cand(SmartKind.DATE_TIME, m.range.first, m.range.last + 1, normalized)
        }

        out += dates
        out += times

        // Merge an adjacent date + time into one span ("23 Dec 2026, 14:30",
        // "٢٣ ديسمبر ٢٠٢٦ الساعة ٥ مساءً"). The merged candidate is longer
        // than its parts, so overlap resolution prefers it.
        val gap = Regex("""^\s*(?:,|at|في|الساعة|الساعه|um|@)?\s*$""", RegexOption.IGNORE_CASE)
        for (date in dates) {
            if ("T" in date.normalized) continue
            for (time in times) {
                val (first, second) = if (date.end <= time.start) date to time else time to date
                if (second.start - first.end !in 0..14) continue
                if (!gap.matches(text.substring(first.end, second.start))) continue
                out += Cand(
                    SmartKind.DATE_TIME, first.start, second.end,
                    "${date.normalized}T${time.normalized}",
                )
            }
        }
    }

    // ------------------------------------------------------------------
    // Address (heuristics)
    // ------------------------------------------------------------------

    private val ADDRESS_EN = Regex(
        LB + """${D}{1,5}[A-Za-z]?\s+(?:(?:[A-Z][A-Za-z'.\-]*|${D}+(?:st|nd|rd|th))\s+){0,4}(?:Street|St|Road|Rd|Avenue|Ave|Boulevard|Blvd|Lane|Ln|Drive|Dr|Square|Sq|Corniche|Alley|Highway|Hwy|Parkway|Place|Pl|Court|Ct)\.?(?:\s*,\s*[A-Z][A-Za-z'.\-]*(?:\s+[A-Z][A-Za-z'.\-]*){0,2}){0,2}""" + LA
    )
    private val ADDRESS_ORDINAL = Regex(
        LB + """${D}+(?:st|nd|rd|th)\s+(?:Avenue|Street|Road|Boulevard)""" + LA
    )
    private val ADDRESS_PO_BOX = Regex(
        """(?i)${LB}P\.?\s?O\.?\s?Box\s+${D}+""" + LA
    )
    private val ADDRESS_DE = Regex(
        LB + """(?:[A-ZÄÖÜ][A-Za-zÄÖÜäöüß.\-]*\s+)?[A-ZÄÖÜ][A-Za-zÄÖÜäöüß.\-]*?(?:straße|strasse|traße|trasse|str\.|Str\.|Straße|Strasse|weg|Weg|platz|Platz|allee|Allee|ring|Ring|damm|Damm|ufer|Ufer|gasse|Gasse)\s+${D}{1,4}[a-z]?(?:\s*,\s*${D}{5}\s+[A-ZÄÖÜ][A-Za-zÄÖÜäöüß.\-]*)?""" + LA
    )
    private const val AR_WORD = "[\\u0621-\\u064A\\u066E-\\u06D3]+"
    private const val AR_NAME_WORD =
        "(?:(?!(?:رقم|عمارة|برج|منزل)(?:\\s|$))" + AR_WORD + ")"
    private val ADDRESS_AR = Regex(
        """(?:(${D}{1,4})\s+)?(شارع|طريق|ميدان|كورنيش|حي|منطقة|مدينة|قرية)\s+(${AR_NAME_WORD}(?:\s+${AR_NAME_WORD}){0,3})(?:\s+(رقم|عمارة|برج|منزل)\s+(${D}+))?(?:\s*،\s*(${AR_NAME_WORD}(?:\s+${AR_NAME_WORD})?))?"""
    )
    private val ADDRESS_AR_PO_BOX = Regex("""صندوق\s+بريد\s+${D}+""")

    private val AR_ADDRESS_STOPWORDS = setOf(
        "في", "من", "إلى", "الى", "عند", "بجوار", "أمام", "خلف", "قرب", "اليوم",
        "غدا", "غدًا", "الآن", "ثم", "أو", "على", "بعد", "قبل", "الدور", "شقة",
        "رقم", "عمارة", "برج", "منزل", "اتصل", "هاتف",
    )

    private fun normalizeAddress(raw: String): String =
        asciiDigits(raw).replace(Regex("""\s+"""), " ").trim().trimEnd(',', '،', '.')

    private fun collectAddress(text: String, out: MutableList<Cand>) {
        for (regex in listOf(ADDRESS_EN, ADDRESS_ORDINAL, ADDRESS_PO_BOX, ADDRESS_DE, ADDRESS_AR_PO_BOX)) {
            for (m in regex.findAll(text)) {
                add(
                    out, SmartKind.ADDRESS, m.range.first, m.range.last + 1,
                    normalizeAddress(m.value),
                )
            }
        }
        for (m in ADDRESS_AR.findAll(text)) {
            val g = m.groupValues
            // Trim trailing stopwords the greedy name pattern swallowed
            // ("شارع التحرير في القاهرة" — the address ends before في).
            val nameWords = g[3].split(' ').takeWhile { it !in AR_ADDRESS_STOPWORDS }
            if (nameWords.isEmpty()) continue
            val name = nameWords.joinToString(" ")
            val cityWords = g[6].split(' ').filter { it.isNotEmpty() }
                .takeWhile { it !in AR_ADDRESS_STOPWORDS }
            val raw = buildString {
                if (g[1].isNotEmpty()) append(g[1]).append(' ')
                append(g[2]).append(' ').append(name)
                if (g[4].isNotEmpty()) append(' ').append(g[4]).append(' ').append(g[5])
                if (cityWords.isNotEmpty()) append("، ").append(cityWords.joinToString(" "))
            }
            // The span must be a raw slice: only keep it if the rebuilt form
            // is a prefix of the match (it is, unless stopword trimming cut
            // into the middle, in which case fall back to the name part).
            val matchStart = m.range.first
            val spanEnd = when {
                text.startsWith(raw, matchStart) -> matchStart + raw.length
                else -> {
                    val head = (if (g[1].isNotEmpty()) g[1] + " " else "") + g[2] + " " + name
                    if (!text.startsWith(head, matchStart)) continue
                    matchStart + head.length
                }
            }
            add(
                out, SmartKind.ADDRESS, matchStart, spanEnd,
                normalizeAddress(text.substring(matchStart, spanEnd)),
            )
        }
    }
}
