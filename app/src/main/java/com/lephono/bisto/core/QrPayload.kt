package com.lephono.bisto.core

/**
 * Item 16 (1.9.28): what a scanned QR code actually contains, pure
 * parsing. Lephono's own QR share is a vCard (parsed by data.VCard);
 * other phones/apps emit MECARD, `tel:`/`smsto:` links, or a bare
 * number. Anything else is reported honestly as not-a-contact by the
 * UI — never guessed into a contact.
 */
object QrPayload {

    enum class Kind { VCARD, MECARD, TEL, SMS, PLAIN_NUMBER, UNKNOWN }

    data class Parsed(
        val kind: Kind,
        val name: String = "",
        val numbers: List<String> = emptyList(),
        val emails: List<String> = emptyList(),
        val note: String = "",
        val company: String = "",
        val birthday: String? = null,
        val urls: List<String> = emptyList()
    ) {
        val isContact: Boolean
            get() = kind != Kind.UNKNOWN &&
                (name.isNotBlank() || numbers.isNotEmpty() ||
                    emails.isNotEmpty())
    }

    fun classify(text: String): Kind {
        val t = text.trim()
        return when {
            t.isEmpty() -> Kind.UNKNOWN
            t.contains("BEGIN:VCARD", ignoreCase = true) -> Kind.VCARD
            t.startsWith("MECARD:", ignoreCase = true) -> Kind.MECARD
            t.startsWith("tel:", ignoreCase = true) -> Kind.TEL
            t.startsWith("smsto:", ignoreCase = true) ||
                t.startsWith("sms:", ignoreCase = true) -> Kind.SMS
            isPlainNumber(t) -> Kind.PLAIN_NUMBER
            else -> Kind.UNKNOWN
        }
    }

    /**
     * Parse everything except vCard (data.VCard owns that format and
     * its Lephono X- properties). Returns null for vCard text and
     * for anything that is not a contact payload.
     */
    fun parse(text: String): Parsed? {
        val t = text.trim()
        return when (classify(t)) {
            Kind.VCARD, Kind.UNKNOWN -> null
            Kind.MECARD -> parseMecard(t)
            Kind.TEL -> Parsed(
                kind = Kind.TEL,
                numbers = listOf(t.substring(4).trim())
                    .filter { Phones.digits(it).isNotEmpty() }
            ).takeIf { it.isContact }
            Kind.SMS -> {
                // smsto:number:body / sms:number?body=…
                val rest = t.substringAfter(':')
                val number = rest.substringBefore(':').substringBefore('?')
                    .trim()
                val body = when {
                    rest.contains(":") -> rest.substringAfter(':')
                    rest.contains("body=") ->
                        rest.substringAfter("body=").substringBefore('&')
                    else -> ""
                }
                Parsed(
                    kind = Kind.SMS,
                    numbers = listOf(number)
                        .filter { Phones.digits(it).isNotEmpty() },
                    note = body.trim()
                ).takeIf { it.isContact }
            }
            Kind.PLAIN_NUMBER -> Parsed(
                kind = Kind.PLAIN_NUMBER,
                numbers = listOf(t)
            )
        }
    }

    private fun isPlainNumber(text: String): Boolean {
        if (text.length > 32) return false
        val digits = Phones.digits(text)
        if (digits.length < 5) return false
        // Only number punctuation may surround the digits.
        return text.all {
            it.isDigit() || it in "+()-. \u00A0" ||
                it in '٠'..'٩' || it in '۰'..'۹'
        }
    }

    /**
     * MECARD:N:Family,Given;TEL:…;EMAIL:…;BDAY:YYYYMMDD;ORG:…;
     * URL:…;NOTE:…;; — fields are `KEY:value;`, a doubled `;;` ends
     * the card, and `\:` `\;` `\,` `\\` are escapes inside values.
     */
    fun parseMecard(text: String): Parsed? {
        var rest = text.trim()
        if (!rest.startsWith("MECARD:", ignoreCase = true)) return null
        rest = rest.substring(7)
        var name = ""
        var note = ""
        var company = ""
        var birthday: String? = null
        val numbers = ArrayList<String>()
        val emails = ArrayList<String>()
        val urls = ArrayList<String>()
        for (field in splitEscaped(rest, ';')) {
            if (field.isBlank()) continue
            val colon = indexOfUnescaped(field, ':')
            if (colon <= 0) continue
            val key = field.substring(0, colon).trim().uppercase()
            val value = unescape(field.substring(colon + 1)).trim()
            if (value.isEmpty()) continue
            when (key) {
                "N" -> name = value.split(',')
                    .map { it.trim() }.filter { it.isNotEmpty() }
                    .reversed().joinToString(" ")
                "TEL" -> numbers.add(value)
                "EMAIL" -> emails.add(value)
                "ORG" -> company = value.substringBefore(';').trim()
                "URL" -> urls.add(value)
                "NOTE" -> note = value
                "BDAY" -> birthday = normalizeBirthday(value)
            }
        }
        return Parsed(
            kind = Kind.MECARD,
            name = name,
            numbers = numbers.distinct(),
            emails = emails.distinct(),
            note = note,
            company = company,
            birthday = birthday,
            urls = urls.distinct()
        ).takeIf { it.isContact }
    }

    /** MECARD/vCard compact `YYYYMMDD` -> stored `YYYY-MM-DD`. */
    fun normalizeBirthday(value: String): String? {
        val t = value.trim()
        val parts = Birthday.parse(t) ?: return null
        return Birthday.format(parts, includeYear = parts.year != null)
    }

    private fun splitEscaped(text: String, separator: Char): List<String> {
        val out = ArrayList<String>()
        val current = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && i + 1 < text.length) {
                current.append(c).append(text[i + 1])
                i += 2
            } else if (c == separator) {
                out.add(current.toString())
                current.clear()
                i++
            } else {
                current.append(c)
                i++
            }
        }
        out.add(current.toString())
        return out
    }

    private fun indexOfUnescaped(text: String, target: Char): Int {
        var i = 0
        while (i < text.length) {
            if (text[i] == '\\') {
                i += 2
                continue
            }
            if (text[i] == target) return i
            i++
        }
        return -1
    }

    private fun unescape(value: String): String {
        val sb = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                when (val next = value[i + 1]) {
                    'n', 'N' -> sb.append('\n')
                    else -> sb.append(next)
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}
