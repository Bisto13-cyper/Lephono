package com.lephono.bisto.core

/**
 * Safe link handling for contact websites / custom fields, message bubbles
 * and notes (1.9). Pure logic, no Android types, so it is unit-testable.
 *
 * Only an allowlist of schemes may ever reach ACTION_VIEW: http, https,
 * mailto, tel, sms, smsto, geo and market. Anything else (javascript:,
 * file:, intent:, content:, data:, blob:, vbscript:, …) is refused, in
 * stored fields and in free text alike. A bare host ("example.com/path",
 * "www.example.com") gets https:// added; a bare email gets mailto:.
 */
object Links {

    val SAFE_SCHEMES = setOf(
        "http", "https", "mailto", "tel", "sms", "smsto", "geo", "market"
    )

    /** One link found in free text: [start]..[end] in the source, [url] normalised. */
    data class Found(val start: Int, val end: Int, val url: String)

    private val SCHEME = Regex("^([A-Za-z][A-Za-z0-9+.-]*):(.*)$", RegexOption.DOT_MATCHES_ALL)

    // A dotted host with a plausible TLD, optional port/path/query/fragment.
    // Deliberately conservative so "version 1.9.0" or "call at 5.30" in a
    // message does not turn into a link.
    private val BARE_HOST = Regex(
        "^(www\\.)?[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?" +
            "(\\.[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?)+" +
            "(:[0-9]{1,5})?([/?#]\\S*)?$"
    )

    private val EMAIL = Regex(
        "^[A-Za-z0-9._%+-]+@[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?" +
            "(\\.[A-Za-z]{2,})+$"
    )

    private val KNOWN_TLDS = setOf(
        "com", "net", "org", "edu", "gov", "io", "co", "me", "app", "dev",
        "info", "biz", "online", "site", "xyz", "tv", "cc", "eg", "de", "uk",
        "us", "sa", "ae", "ma", "dz", "tn", "jo", "lb", "ps", "qa", "kw",
        "om", "bh", "iq", "sy", "ye", "ly", "sd", "fr", "es", "it", "nl",
        "be", "ch", "at", "pl", "ru", "tr", "in", "cn", "jp", "kr", "br",
        "au", "ca", "mx", "za", "ng", "ke", "gh", "link", "live", "club",
        "shop", "store", "tech", "pro", "mobi", "name", "ai", "gg", "ly"
    )

    /**
     * Normalise one stored value (website field, custom-field value) into an
     * openable URL, or null when it is not a safe link. Surrounding spaces
     * and angle brackets are tolerated; embedded spaces are not.
     */
    fun normalize(raw: String?): String? {
        var text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (text.startsWith("<") && text.endsWith(">") && text.length > 2) {
            text = text.substring(1, text.length - 1).trim()
        }
        if (text.any { it.isWhitespace() }) return null

        val schemeMatch = SCHEME.matchEntire(text)
        if (schemeMatch != null) {
            val scheme = schemeMatch.groupValues[1].lowercase()
            val rest = schemeMatch.groupValues[2]
            // "example.com:8080/path" looks like a scheme to the regex but is
            // really host:port — treat a dotted "scheme" as a bare host.
            if ('.' !in scheme) {
                if (scheme !in SAFE_SCHEMES) return null
                if (rest.isBlank()) return null
                if ((scheme == "http" || scheme == "https") && !rest.startsWith("//")) {
                    // "https:example.com" from sloppy data: repair it.
                    val host = rest.trimStart('/')
                    return if (isBareHost(host)) "$scheme://$host" else null
                }
                return "$scheme:$rest"
            }
        }
        if (text.startsWith("//")) {
            val host = text.substring(2)
            return if (isBareHost(host)) "https://$host" else null
        }
        if (EMAIL.matches(text)) return "mailto:$text"
        if (isBareHost(text)) return "https://$text"
        return null
    }

    fun isOpenable(raw: String?): Boolean = normalize(raw) != null

    private fun isBareHost(text: String): Boolean {
        if (!BARE_HOST.matches(text)) return false
        val host = text.substringBefore('/').substringBefore('?')
            .substringBefore('#').substringBefore(':')
        val tld = host.substringAfterLast('.').lowercase()
        // www.* is unambiguous; otherwise require a known TLD so plain
        // dotted words ("notes.txt", "1.9.0") stay plain text.
        return host.startsWith("www.", ignoreCase = true) || tld in KNOWN_TLDS
    }

    /**
     * Find every safe link in free text (message bubble, note). Trailing
     * sentence punctuation is left out of the link; a closing bracket is
     * kept only when the link itself opened one.
     */
    fun find(text: String): List<Found> {
        if (text.isEmpty()) return emptyList()
        val out = ArrayList<Found>()
        var i = 0
        while (i < text.length) {
            // Candidate tokens run to the next whitespace.
            if (text[i].isWhitespace()) {
                i++
                continue
            }
            var j = i
            while (j < text.length && !text[j].isWhitespace()) j++
            scanToken(text, i, j, out)
            i = j
        }
        return out
    }

    private fun scanToken(text: String, from: Int, to: Int, out: MutableList<Found>) {
        // A token may hold a link after punctuation: "(see https://x.y)".
        var start = from
        while (start < to && text[start] in "([{\"'<") start++
        var end = to
        while (end > start && text[end - 1] in ".,;:!?\"'>") end--
        while (end > start && text[end - 1] in ")]}") {
            val closer = text[end - 1]
            val opener = when (closer) {
                ')' -> '('
                ']' -> '['
                else -> '{'
            }
            val slice = text.substring(start, end)
            if (slice.count { it == opener } >= slice.count { it == closer }) break
            end--
        }
        if (end <= start) return
        val token = text.substring(start, end)
        val url = normalize(token)
        if (url != null) {
            out.add(Found(start, end, url))
            return
        }
        // "link:https://x.y" or "go:www.x.y" — retry after a leading label
        // only when what follows is itself an explicit safe-scheme URL.
        val colon = token.indexOf(':')
        if (colon > 0) {
            val tail = token.substring(colon + 1)
            val tailUrl = normalize(tail)
            val tailScheme = SCHEME.matchEntire(tail)?.groupValues?.get(1)?.lowercase()
            if (tailUrl != null && tailScheme in SAFE_SCHEMES) {
                out.add(Found(start + colon + 1, end, tailUrl))
            }
        }
    }
}
