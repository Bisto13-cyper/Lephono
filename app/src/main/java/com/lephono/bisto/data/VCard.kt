package com.lephono.bisto.data

import com.lephono.bisto.core.Contact

/** A small vCard 3.0 writer and a forgiving reader, enough for name, numbers, birthday and links. */
object VCard {

    data class Parsed(val name: String, val numbers: List<String>, val birthday: String?, val urls: List<String>)

    fun build(contact: Contact, birthday: String?, websites: List<String>): String {
        val sb = StringBuilder()
        sb.append("BEGIN:VCARD\r\nVERSION:3.0\r\n")
        sb.append("FN:").append(escape(contact.name)).append("\r\n")
        sb.append("N:").append(escape(contact.name)).append(";;;;\r\n")
        for (n in contact.numbers) {
            sb.append("TEL;TYPE=CELL:").append(n.number).append("\r\n")
        }
        if (!birthday.isNullOrBlank()) sb.append("BDAY:").append(birthday).append("\r\n")
        for (w in websites) sb.append("URL:").append(escape(w)).append("\r\n")
        sb.append("NOTE:Exported from Lephono\r\n")
        sb.append("END:VCARD\r\n")
        return sb.toString()
    }

    fun parse(text: String): List<Parsed> {
        val out = ArrayList<Parsed>()
        var name = ""
        var birthday: String? = null
        val numbers = ArrayList<String>()
        val urls = ArrayList<String>()
        var inCard = false

        fun flush() {
            if (name.isNotBlank() || numbers.isNotEmpty()) {
                out.add(
                    Parsed(
                        name.ifBlank { numbers.firstOrNull() ?: "Contact" },
                        numbers.toList(),
                        birthday,
                        urls.toList()
                    )
                )
            }
            name = ""
            birthday = null
            numbers.clear()
            urls.clear()
        }

        for (raw in text.split("\n")) {
            val line = raw.trim().removeSuffix("\r")
            if (line.isEmpty()) continue
            when {
                line.equals("BEGIN:VCARD", true) -> {
                    inCard = true
                    name = ""
                    birthday = null
                    numbers.clear()
                    urls.clear()
                }
                line.equals("END:VCARD", true) -> {
                    if (inCard) flush()
                    inCard = false
                }
                !inCard -> continue
                line.startsWith("FN:", true) -> name = unescape(line.substring(3))
                line.startsWith("N:", true) && name.isBlank() ->
                    name = unescape(line.substring(2).substringBefore(';'))
                line.startsWith("TEL", true) -> {
                    val value = line.substringAfter(':', "")
                    if (value.isNotBlank()) numbers.add(value.trim())
                }
                line.startsWith("BDAY", true) -> birthday = line.substringAfter(':', "").trim()
                line.startsWith("URL", true) -> {
                    val value = line.substringAfter(':', "")
                    if (value.isNotBlank()) urls.add(value.trim())
                }
            }
        }
        return out
    }

    private fun escape(s: String): String =
        s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\n", " ")

    private fun unescape(s: String): String =
        s.replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\")
}
