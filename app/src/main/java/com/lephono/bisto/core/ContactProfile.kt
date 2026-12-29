package com.lephono.bisto.core

/**
 * 1.9.26 item 2.1 / 4 / 6 pure logic: a contact's Job (title / company /
 * department, every part optional), its Address (street / city / country /
 * postal code / optional map link, every part optional), the maps intent
 * URI for that address, pinned-contact list partitioning, and the
 * relationship-label selection shown next to a name in contact rows.
 *
 * Storage (data layer): title/company/department live in the provider
 * Organization row, street/city/country/postal in the StructuredPostal
 * row (its formatted address is kept in sync as [AddressInfo.formatted]),
 * and the map link + pin flag are Lephono-local (ContactMeta) because the
 * provider has no column for either. Nothing here needs the network: a
 * geo:/https: intent is handed to whatever maps app the owner has.
 */
object ContactProfile {

    data class JobInfo(
        val title: String = "",
        val company: String = "",
        val department: String = ""
    ) {
        val isEmpty: Boolean
            get() = title.isBlank() && company.isBlank() &&
                department.isBlank()

        fun normalized(): JobInfo = JobInfo(
            title.trim(), company.trim(), department.trim()
        )

        /** "Title · Company · Department", filled parts only. */
        fun displayLine(): String = listOf(title, company, department)
            .map { it.trim() }.filter { it.isNotEmpty() }
            .joinToString(" \u00b7 ")
    }

    data class AddressInfo(
        val street: String = "",
        val city: String = "",
        val country: String = "",
        val postalCode: String = "",
        /** Owner-supplied maps link (https:/geo:), Lephono-local. */
        val mapLink: String = "",
        /**
         * Provider formatted address. For contacts saved before the
         * structured fields existed this is the only address text; it is
         * shown as-is until the owner edits the structured parts.
         */
        val formatted: String = ""
    ) {
        val hasStructured: Boolean
            get() = street.isNotBlank() || city.isNotBlank() ||
                country.isNotBlank() || postalCode.isNotBlank()

        val isEmpty: Boolean
            get() = !hasStructured && mapLink.isBlank() &&
                formatted.isBlank()

        fun normalized(): AddressInfo = AddressInfo(
            street.trim(), city.trim(), country.trim(),
            postalCode.trim(), mapLink.trim(), formatted.trim()
        )

        /**
         * One-line address text: the structured parts when any exist,
         * otherwise the legacy formatted address. A map link alone is
         * not address text.
         */
        fun displayText(): String {
            val parts = listOf(street, city, postalCode, country)
                .map { it.trim() }.filter { it.isNotEmpty() }
            return if (parts.isNotEmpty()) parts.joinToString(", ")
            else formatted.trim()
        }
    }

    /** Percent-encode a query value (UTF-8, space as %20, never '+'). */
    fun encodeQuery(value: String): String {
        val out = StringBuilder()
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val c = byte.toInt() and 0xFF
            val unreserved = c in 'A'.code..'Z'.code ||
                c in 'a'.code..'z'.code || c in '0'.code..'9'.code ||
                c == '-'.code || c == '_'.code || c == '.'.code ||
                c == '~'.code
            if (unreserved) {
                out.append(c.toChar())
            } else {
                out.append('%')
                out.append("0123456789ABCDEF"[c shr 4])
                out.append("0123456789ABCDEF"[c and 0xF])
            }
        }
        return out.toString()
    }

    /** geo: URI searching for [address]'s text, or null when it has none. */
    fun geoUri(address: AddressInfo): String? {
        val text = address.displayText()
        if (text.isBlank()) return null
        return "geo:0,0?q=" + encodeQuery(text)
    }

    /**
     * The URI to open for [address]: the owner's map link when it is a
     * plain http/https/geo link (other schemes are never handed to an
     * intent from a contact field), else a geo: search for the address
     * text, else null (nothing openable).
     */
    fun mapUri(address: AddressInfo): String? {
        val link = address.mapLink.trim()
        if (link.isNotEmpty() && link.none { it.isWhitespace() || it.isISOControl() }) {
            val scheme = link.substringBefore(':', "").lowercase()
            if (scheme == "http" || scheme == "https" || scheme == "geo") {
                return link
            }
        }
        return geoUri(address)
    }

    /** Flat field map for backup/codec round-trips (blank parts omitted). */
    fun jobToFields(job: JobInfo): Map<String, String> {
        val j = job.normalized()
        val out = LinkedHashMap<String, String>()
        if (j.title.isNotEmpty()) out["jobTitle"] = j.title
        if (j.company.isNotEmpty()) out["company"] = j.company
        if (j.department.isNotEmpty()) out["department"] = j.department
        return out
    }

    fun jobFromFields(fields: Map<String, String>): JobInfo = JobInfo(
        title = fields["jobTitle"].orEmpty(),
        company = fields["company"].orEmpty(),
        department = fields["department"].orEmpty()
    ).normalized()

    fun addressToFields(address: AddressInfo): Map<String, String> {
        val a = address.normalized()
        val out = LinkedHashMap<String, String>()
        if (a.street.isNotEmpty()) out["street"] = a.street
        if (a.city.isNotEmpty()) out["city"] = a.city
        if (a.country.isNotEmpty()) out["country"] = a.country
        if (a.postalCode.isNotEmpty()) out["postalCode"] = a.postalCode
        if (a.mapLink.isNotEmpty()) out["mapLink"] = a.mapLink
        // The formatted text only needs carrying when it is not already
        // implied by the structured parts (legacy formatted-only rows).
        if (!a.hasStructured && a.formatted.isNotEmpty()) {
            out["address"] = a.formatted
        }
        return out
    }

    fun addressFromFields(fields: Map<String, String>): AddressInfo =
        AddressInfo(
            street = fields["street"].orEmpty(),
            city = fields["city"].orEmpty(),
            country = fields["country"].orEmpty(),
            postalCode = fields["postalCode"].orEmpty(),
            mapLink = fields["mapLink"].orEmpty(),
            formatted = fields["address"].orEmpty()
        ).normalized()
}

/**
 * Item 6 (pin contacts) + item 4 (relationship tag next to the name)
 * list logic, kept pure so the partitioning rules are unit-tested.
 */
object ContactListCore {

    /**
     * Split [contacts] (already in the owner's chosen sort order, which
     * is preserved inside each part) into the pinned section and the
     * normal list. A contact never appears twice: duplicates by lookup
     * key collapse to the first occurrence, and a pinned contact is not
     * repeated below its section. While [searching], there is no pinned
     * section — every match shows once, pinned or not.
     */
    fun partitionPinned(
        contacts: List<Contact>,
        pinnedKeys: Set<String>,
        searching: Boolean
    ): Pair<List<Contact>, List<Contact>> {
        val deduped = contacts.distinctBy { it.lookupKey }
        if (searching || pinnedKeys.isEmpty()) {
            return emptyList<Contact>() to deduped
        }
        val pinned = deduped.filter { it.lookupKey in pinnedKeys }
        val rest = deduped.filter { it.lookupKey !in pinnedKeys }
        return pinned to rest
    }

    /**
     * Pin keys that still belong to an existing contact. Pins for
     * deleted contacts are dropped so the store cannot accumulate
     * ghosts (and a re-created contact never inherits a stale pin).
     */
    fun prunePinned(
        pinnedKeys: Set<String>,
        existingKeys: Set<String>
    ): Set<String> = pinnedKeys.intersect(existingKeys)

    /**
     * Relationship labels to show next to a contact's name (item 4):
     * trimmed, blanks dropped, duplicates collapsed, at most [max].
     * Empty means "show nothing" — no placeholder.
     */
    fun selectRelationLabels(
        labels: List<String>,
        max: Int = 3
    ): List<String> = labels.map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(max.coerceAtLeast(0))
}
