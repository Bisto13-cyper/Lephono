package com.lephono.bisto.data

import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.ContactTransfer
import com.lephono.bisto.core.TagDefs

/**
 * A small vCard 3.0 writer and a forgiving reader: name, phones, emails,
 * birthday, links, note, organisation (ORG company;department, TITLE),
 * structured address (ADR street/city/postal/country), map link and
 * pinned flag (X-LEPHONO-MAP-LINK / X-LEPHONO-PINNED, no standard
 * property exists) and Lephono custom fields
 * (X-LEPHONO-CUSTOM:label=value, so a round-trip keeps them).
 *
 * Groups ride in the standard CATEGORIES property. Tags are per-field
 * in this app, which vCard has no standard form for, so they ride in
 * X-LEPHONO-FIELD-TAG:category|name|kind|value (kind phone/email, the
 * exact field value the tag pins to) and X-LEPHONO-TAG:category|name
 * for a contact-level assignment with no field pin. Other apps ignore
 * the X- properties; a Lephono round-trip keeps the associations.
 * What vCard cannot carry: whether a tag definition was contact-local,
 * and group members that are bare numbers with no contact.
 */
object VCard {

    data class Parsed(
        val name: String,
        val numbers: List<String>,
        val birthday: String?,
        val urls: List<String>,
        val emails: List<String> = emptyList(),
        val note: String = "",
        val company: String = "",
        // 1.9.28 item 5: job/address parts (ORG/TITLE/ADR + X- props).
        val jobTitle: String = "",
        val department: String = "",
        val street: String = "",
        val city: String = "",
        val country: String = "",
        val postalCode: String = "",
        /** Formatted address when no structured parts were present. */
        val address: String = "",
        val mapLink: String = "",
        val pinned: Boolean = false,
        val customFields: List<ContactMeta.CustomField> = emptyList(),
        val groups: List<String> = emptyList(),
        val tags: List<ContactTransfer.TagRef> = emptyList()
    )

    fun build(contact: Contact, birthday: String?, websites: List<String>): String =
        build(contact, birthday, websites, emptyList(), "")

    fun build(
        contact: Contact,
        birthday: String?,
        websites: List<String>,
        customFields: List<ContactMeta.CustomField>,
        note: String
    ): String {
        val sb = StringBuilder()
        sb.append("BEGIN:VCARD\r\nVERSION:3.0\r\n")
        sb.append("FN:").append(escape(contact.name)).append("\r\n")
        sb.append("N:").append(escape(contact.name)).append(";;;;\r\n")
        for (n in contact.numbers) {
            sb.append("TEL;TYPE=CELL:").append(n.number).append("\r\n")
        }
        for (e in contact.emails) {
            sb.append("EMAIL;TYPE=HOME:").append(escape(e.address)).append("\r\n")
        }
        if (!birthday.isNullOrBlank()) sb.append("BDAY:").append(birthday).append("\r\n")
        for (w in websites) sb.append("URL:").append(escape(w)).append("\r\n")
        for (f in customFields) {
            sb.append("X-LEPHONO-CUSTOM:")
                .append(escape(f.label)).append('=').append(escape(f.value))
                .append("\r\n")
        }
        if (note.isNotBlank()) {
            sb.append("NOTE:").append(escape(note)).append("\r\n")
        } else {
            sb.append("NOTE:Exported from Lephono\r\n")
        }
        sb.append("END:VCARD\r\n")
        return sb.toString()
    }

    /**
     * [build] plus job/address (item 5): ORG:company;department,
     * TITLE, ADR:;;street;city;;postal;country, and the Lephono-local
     * map link / pin as X- properties other apps ignore.
     */
    fun build(
        contact: Contact,
        birthday: String?,
        websites: List<String>,
        customFields: List<ContactMeta.CustomField>,
        note: String,
        job: com.lephono.bisto.core.ContactProfile.JobInfo,
        address: com.lephono.bisto.core.ContactProfile.AddressInfo,
        pinned: Boolean = false
    ): String {
        val base = build(contact, birthday, websites, customFields, note)
        val extra = StringBuilder()
        if (job.company.isNotBlank() || job.department.isNotBlank()) {
            extra.append("ORG:").append(escape(job.company))
            if (job.department.isNotBlank()) {
                extra.append(';').append(escape(job.department))
            }
            extra.append("\r\n")
        }
        if (job.title.isNotBlank()) {
            extra.append("TITLE:").append(escape(job.title)).append("\r\n")
        }
        if (address.hasStructured || address.formatted.isNotBlank()) {
            // ADR components: pobox;ext;street;city;region;postal;country.
            // A legacy formatted-only address rides the street slot so
            // other apps still show it; Lephono import reads it back as
            // the formatted address when no other part is present.
            val street = address.street.ifBlank { address.formatted }
            extra.append("ADR:;;").append(escape(street)).append(';')
                .append(escape(address.city)).append(";;")
                .append(escape(address.postalCode)).append(';')
                .append(escape(address.country)).append("\r\n")
        }
        if (address.mapLink.isNotBlank()) {
            extra.append("X-LEPHONO-MAP-LINK:")
                .append(escape(address.mapLink)).append("\r\n")
        }
        if (pinned) extra.append("X-LEPHONO-PINNED:1\r\n")
        if (extra.isEmpty()) return base
        return base.removeSuffix("END:VCARD\r\n") + extra + "END:VCARD\r\n"
    }

    /** [build] plus group (CATEGORIES) and per-field tag associations. */
    fun build(
        contact: Contact,
        birthday: String?,
        websites: List<String>,
        customFields: List<ContactMeta.CustomField>,
        note: String,
        groups: List<String>,
        tags: List<ContactTransfer.TagRef>
    ): String {
        val base = build(contact, birthday, websites, customFields, note)
        val extra = StringBuilder()
        val cleanGroups = groups.map { it.trim() }.filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
        if (cleanGroups.isNotEmpty()) {
            extra.append("CATEGORIES:")
                .append(cleanGroups.joinToString(",") { escape(it) })
                .append("\r\n")
        }
        for (tag in tags) {
            if (tag.name.isBlank()) continue
            if (tag.kind != null && tag.value.isNotBlank()) {
                extra.append("X-LEPHONO-FIELD-TAG:")
                    .append(escapePart(tag.category)).append('|')
                    .append(escapePart(tag.name)).append('|')
                    .append(escapePart(tag.kind)).append('|')
                    .append(escapePart(tag.value)).append("\r\n")
            } else {
                extra.append("X-LEPHONO-TAG:")
                    .append(escapePart(tag.category)).append('|')
                    .append(escapePart(tag.name)).append("\r\n")
            }
        }
        if (extra.isEmpty()) return base
        return base.removeSuffix("END:VCARD\r\n") + extra + "END:VCARD\r\n"
    }

    /**
     * Everything at once: job/address/pin plus groups/tags (item 5).
     * This is the overload export wiring should call.
     */
    fun build(
        contact: Contact,
        birthday: String?,
        websites: List<String>,
        customFields: List<ContactMeta.CustomField>,
        note: String,
        job: com.lephono.bisto.core.ContactProfile.JobInfo,
        address: com.lephono.bisto.core.ContactProfile.AddressInfo,
        pinned: Boolean,
        groups: List<String>,
        tags: List<ContactTransfer.TagRef>
    ): String {
        val withJob = build(
            contact, birthday, websites, customFields, note,
            job, address, pinned
        )
        if (groups.isEmpty() && tags.isEmpty()) return withJob
        // Reuse the groups/tags writer on a bare card, then splice its
        // extra lines into the job/address card before END:VCARD.
        val bare = build(
            contact, null, emptyList(), emptyList(), "", groups, tags
        )
        val extra = bare.lines()
            .filter {
                it.startsWith("CATEGORIES:") ||
                    it.startsWith("X-LEPHONO-FIELD-TAG:") ||
                    it.startsWith("X-LEPHONO-TAG:")
            }
            .joinToString("\r\n")
        if (extra.isEmpty()) return withJob
        return withJob.removeSuffix("END:VCARD\r\n") + extra +
            "\r\nEND:VCARD\r\n"
    }

    /** One .vcf holding every card; [extrasFor] supplies birthday/links/fields. */
    fun buildAll(
        contacts: List<Contact>,
        extrasFor: (Contact) -> Triple<String?, List<String>, List<ContactMeta.CustomField>>
    ): String = contacts.joinToString("") { contact ->
        val (birthday, websites, fields) = extrasFor(contact)
        build(contact, birthday, websites, fields, "")
    }

    fun parse(text: String): List<Parsed> {
        val out = ArrayList<Parsed>()
        var name = ""
        var birthday: String? = null
        var note = ""
        var company = ""
        var jobTitle = ""
        var department = ""
        var street = ""
        var city = ""
        var country = ""
        var postalCode = ""
        var mapLink = ""
        var pinned = false
        val numbers = ArrayList<String>()
        val urls = ArrayList<String>()
        val emails = ArrayList<String>()
        val fields = ArrayList<ContactMeta.CustomField>()
        val groups = ArrayList<String>()
        val tags = ArrayList<ContactTransfer.TagRef>()
        var inCard = false

        fun reset() {
            name = ""
            birthday = null
            note = ""
            company = ""
            jobTitle = ""
            department = ""
            street = ""
            city = ""
            country = ""
            postalCode = ""
            mapLink = ""
            pinned = false
            numbers.clear()
            urls.clear()
            emails.clear()
            fields.clear()
            groups.clear()
            tags.clear()
        }

        fun flush() {
            if (name.isNotBlank() || numbers.isNotEmpty() || emails.isNotEmpty()) {
                out.add(
                    Parsed(
                        name.ifBlank {
                            numbers.firstOrNull() ?: emails.firstOrNull() ?: "Contact"
                        },
                        numbers.toList(),
                        birthday,
                        urls.toList(),
                        emails.toList(),
                        if (note == "Exported from Lephono") "" else note,
                        company,
                        jobTitle,
                        department,
                        // Street-only ADR with no other part is the
                        // legacy formatted address (see build).
                        if (city.isBlank() && country.isBlank() &&
                            postalCode.isBlank()
                        ) "" else street,
                        city,
                        country,
                        postalCode,
                        if (city.isBlank() && country.isBlank() &&
                            postalCode.isBlank()
                        ) street else "",
                        mapLink,
                        pinned,
                        fields.toList(),
                        groups.distinctBy { it.lowercase() },
                        tags.toList()
                    )
                )
            }
            reset()
        }

        // Unfold continuation lines (a leading space/tab continues the last line).
        val lines = ArrayList<String>()
        for (raw in text.split("\n")) {
            val line = raw.removeSuffix("\r")
            if ((line.startsWith(" ") || line.startsWith("\t")) && lines.isNotEmpty()) {
                lines[lines.size - 1] = lines[lines.size - 1] + line.substring(1)
            } else {
                lines.add(line)
            }
        }

        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val upper = line.uppercase()
            // Property name is before the first ';' (params) or ':' (value).
            val prop = upper.substringBefore(':').substringBefore(';')
            val value = line.substringAfter(':', "")
            when {
                upper == "BEGIN:VCARD" -> {
                    inCard = true
                    reset()
                }
                upper == "END:VCARD" -> {
                    if (inCard) flush()
                    inCard = false
                }
                !inCard -> continue
                prop == "FN" -> name = unescape(value)
                prop == "N" && name.isBlank() ->
                    name = unescape(value).split(";").filter { it.isNotBlank() }
                        .reversed().joinToString(" ").trim()
                        .ifBlank { unescape(value.substringBefore(';')) }
                prop == "TEL" -> if (value.isNotBlank()) numbers.add(value.trim())
                prop == "EMAIL" -> if (value.isNotBlank()) {
                    emails.add(unescape(value).trim())
                }
                prop == "BDAY" -> birthday = value.trim().ifBlank { null }
                prop == "URL" -> if (value.isNotBlank()) urls.add(value.trim())
                prop == "NOTE" -> note = unescape(value)
                prop == "ORG" -> {
                    val parts = splitEscaped(value, ';')
                    company = unescape(parts.getOrElse(0) { "" })
                    department = unescape(parts.getOrElse(1) { "" })
                }
                prop == "TITLE" -> jobTitle = unescape(value)
                prop == "ADR" -> {
                    // pobox;ext;street;city;region;postal;country
                    val parts = splitEscaped(value, ';')
                        .map { unescape(it).trim() }
                    street = parts.getOrElse(2) { "" }
                    city = parts.getOrElse(3) { "" }
                    postalCode = parts.getOrElse(5) { "" }
                    country = parts.getOrElse(6) { "" }
                }
                prop == "X-LEPHONO-MAP-LINK" -> mapLink = unescape(value)
                prop == "X-LEPHONO-PINNED" ->
                    pinned = value.trim() == "1" ||
                        value.trim().equals("true", ignoreCase = true)
                prop == "X-LEPHONO-CUSTOM" -> {
                    val eq = value.indexOf('=')
                    if (eq > 0) {
                        fields.add(
                            ContactMeta.CustomField(
                                unescape(value.substring(0, eq)),
                                unescape(value.substring(eq + 1))
                            )
                        )
                    }
                }
                prop == "CATEGORIES" || prop == "X-LEPHONO-GROUP" -> {
                    // CATEGORIES is a comma list; escaped commas are
                    // part of a title, so split on unescaped commas.
                    splitEscaped(value, ',').forEach { title ->
                        val clean = unescape(title).trim()
                        if (clean.isNotEmpty()) groups.add(clean)
                    }
                }
                prop == "X-LEPHONO-FIELD-TAG" -> {
                    val parts = splitEscaped(value, '|')
                        .map { unescapePart(it) }
                    if (parts.size >= 4 && parts[1].isNotBlank() &&
                        (parts[2] == TagDefs.PHONE ||
                            parts[2] == TagDefs.EMAIL) &&
                        parts[3].isNotBlank()
                    ) {
                        tags.add(
                            ContactTransfer.TagRef(
                                name = parts[1],
                                category = TagDefs.normalizeCategory(parts[0]),
                                kind = parts[2],
                                value = parts.subList(3, parts.size)
                                    .joinToString("|")
                            )
                        )
                    }
                }
                prop == "X-LEPHONO-TAG" -> {
                    val parts = splitEscaped(value, '|')
                        .map { unescapePart(it) }
                    if (parts.size >= 2 && parts[1].isNotBlank()) {
                        tags.add(
                            ContactTransfer.TagRef(
                                name = parts[1],
                                category = TagDefs.normalizeCategory(parts[0])
                            )
                        )
                    } else if (value.isNotBlank()) {
                        tags.add(
                            ContactTransfer.TagRef(name = unescape(value).trim())
                        )
                    }
                }
            }
        }
        if (inCard) flush()
        return out
    }

    /** Split on [sep] that is not backslash-escaped. */
    private fun splitEscaped(s: String, sep: Char): List<String> {
        val out = ArrayList<String>()
        val current = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                current.append(c).append(s[i + 1])
                i += 2
            } else if (c == sep) {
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

    /** Escape one |-separated part (pipe itself included). */
    private fun escapePart(s: String): String =
        escape(s).replace("|", "\\|")

    private fun unescapePart(s: String): String =
        unescape(s.replace("\\|", "|"))

    private fun escape(s: String): String =
        s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")
            .replace("=", "\\=").replace("\n", "\\n")

    private fun unescape(s: String): String =
        s.replace("\\n", "\n").replace("\\,", ",").replace("\\;", ";")
            .replace("\\=", "=").replace("\\\\", "\\")
}
