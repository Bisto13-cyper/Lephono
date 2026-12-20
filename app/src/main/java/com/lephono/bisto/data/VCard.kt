package com.lephono.bisto.data

import com.lephono.bisto.core.Contact

/**
 * A small vCard 3.0 writer and a forgiving reader: name, phones, emails,
 * birthday, links, note, organisation and Lephono custom fields
 * (X-LEPHONO-CUSTOM:label=value, so a round-trip keeps them).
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
        val customFields: List<ContactMeta.CustomField> = emptyList()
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
        val numbers = ArrayList<String>()
        val urls = ArrayList<String>()
        val emails = ArrayList<String>()
        val fields = ArrayList<ContactMeta.CustomField>()
        var inCard = false

        fun reset() {
            name = ""
            birthday = null
            note = ""
            company = ""
            numbers.clear()
            urls.clear()
            emails.clear()
            fields.clear()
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
                        fields.toList()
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
                prop == "ORG" -> company = unescape(value.substringBefore(';'))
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
            }
        }
        if (inCard) flush()
        return out
    }

    private fun escape(s: String): String =
        s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")
            .replace("=", "\\=").replace("\n", "\\n")

    private fun unescape(s: String): String =
        s.replace("\\n", "\n").replace("\\,", ",").replace("\\;", ";")
            .replace("\\=", "=").replace("\\\\", "\\")
}
