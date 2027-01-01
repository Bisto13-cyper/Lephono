package com.lephono.bisto.core

/**
 * Pure CSV contact import/export logic (Batch A). No Android imports, so the
 * parser, duplicate reasons and merge-field defaults are unit-testable.
 *
 * Import is deliberately preview-first: [parse] never writes anything, bad
 * rows are returned with a reason instead of being silently dropped, and
 * columns Lephono does not understand are named in [ParseResult.unknownColumns]
 * so the UI can warn before a single contact is touched. Export writes a
 * UTF-8 BOM so Excel shows Arabic names correctly instead of mojibake.
 */
object ContactCsv {

    /** One contact as CSV fields, shared by import rows and export rows. */
    data class Row(
        val rowNumber: Int = 0,
        val name: String = "",
        val nickname: String = "",
        val phones: List<String> = emptyList(),
        val emails: List<String> = emptyList(),
        val birthday: String = "",
        val company: String = "",
        val jobTitle: String = "",
        // 1.9.28 item 5: structured job/address parts + local extras.
        val department: String = "",
        val address: String = "",
        val street: String = "",
        val city: String = "",
        val country: String = "",
        val postalCode: String = "",
        val mapLink: String = "",
        val pinned: Boolean = false,
        val note: String = "",
        val websites: List<String> = emptyList(),
        val groups: List<String> = emptyList(),
        val tags: List<String> = emptyList(),
        val starred: Boolean = false,
        val customFields: List<Pair<String, String>> = emptyList()
    ) {
        /** What the preview shows when a row has no name. */
        val displayName: String
            get() = name.ifBlank { nickname }
                .ifBlank { phones.firstOrNull() ?: "" }
                .ifBlank { emails.firstOrNull() ?: "" }
    }

    enum class Field {
        NAME, NICKNAME, PHONES, EMAILS, BIRTHDAY, COMPANY, JOB_TITLE,
        DEPARTMENT, ADDRESS, STREET, CITY, COUNTRY, POSTAL_CODE,
        MAP_LINK, PINNED, NOTE, WEBSITES, GROUPS, TAGS, STARRED,
        CUSTOM_FIELDS
    }

    /** Fields offered (and shown) before export; NAME is always written. */
    val EXPORT_FIELDS: List<Field> = Field.values().toList()

    enum class BadReason {
        NO_IDENTITY, COLUMN_COUNT, INVALID_PHONE, INVALID_EMAIL,
        INVALID_BIRTHDAY, UNTERMINATED_QUOTE, NO_RECOGNIZED_COLUMNS
    }

    data class BadRow(
        val rowNumber: Int,
        val reason: BadReason,
        val preview: String
    )

    data class ParseResult(
        val rows: List<Row> = emptyList(),
        val badRows: List<BadRow> = emptyList(),
        val unknownColumns: List<String> = emptyList(),
        /** Recognised metadata columns that carry no importable value. */
        val ignoredColumns: List<String> = emptyList(),
        val headers: List<String> = emptyList()
    ) {
        val hasRecognizedColumns: Boolean
            get() = headers.isNotEmpty() &&
                unknownColumns.size + ignoredColumns.size < headers.size
    }

    enum class DuplicateReason { SAME_PHONE, SAME_EMAIL, SAME_NAME }

    /** An existing contact (or an earlier file row) a row duplicates. */
    data class Duplicate(
        /** Lookup key of the existing contact; null for an earlier file row. */
        val existingKey: String?,
        /** Row number of the earlier file row; 0 for an existing contact. */
        val earlierRowNumber: Int,
        val existingName: String,
        val reasons: Set<DuplicateReason>,
        /** Full existing values, for merge field choice. */
        val existingRow: Row
    )

    data class AnnotatedRow(val row: Row, val duplicate: Duplicate?)

    enum class DuplicateAction {
        /** Add the chosen imported fields to the existing contact. */
        MERGE,

        /** Import as a separate new contact anyway. */
        KEEP_BOTH,

        /** Delete this row from the import; existing contact untouched. */
        DELETE_ROW
    }

    /** One preview decision: selection, duplicate handling, merge fields. */
    data class Decision(
        val row: Row,
        val selected: Boolean = true,
        val duplicate: Duplicate? = null,
        val action: DuplicateAction = DuplicateAction.DELETE_ROW,
        val mergeFields: Set<Field> = emptySet()
    )

    // ---- Export ----------------------------------------------------------

    /**
     * CSV text for [rows] with only [fields] (NAME always included),
     * prefixed with a UTF-8 BOM. Headers stay English and stable so the
     * file re-imports anywhere; the BOM is what makes Excel render Arabic
     * names instead of garbling them. CRLF line endings, RFC 4180 quoting.
     */
    fun build(rows: List<Row>, fields: Set<Field>): String {
        val chosen = EXPORT_FIELDS.filter { it == Field.NAME || it in fields }
        val phoneCols = maxOf(1, rows.maxOfOrNull { it.phones.size } ?: 1)
        val emailCols = maxOf(1, rows.maxOfOrNull { it.emails.size } ?: 1)
        val webCols = maxOf(1, rows.maxOfOrNull { it.websites.size } ?: 1)

        val headers = ArrayList<String>()
        for (field in chosen) {
            when (field) {
                Field.NAME -> headers.add("Name")
                Field.NICKNAME -> headers.add("Nickname")
                Field.PHONES -> for (i in 1..phoneCols) headers.add("Phone $i")
                Field.EMAILS -> for (i in 1..emailCols) headers.add("Email $i")
                Field.BIRTHDAY -> headers.add("Birthday")
                Field.COMPANY -> headers.add("Company")
                Field.JOB_TITLE -> headers.add("Job Title")
                Field.DEPARTMENT -> headers.add("Department")
                Field.ADDRESS -> headers.add("Address")
                Field.STREET -> headers.add("Street")
                Field.CITY -> headers.add("City")
                Field.COUNTRY -> headers.add("Country")
                Field.POSTAL_CODE -> headers.add("Postal Code")
                Field.MAP_LINK -> headers.add("Map Link")
                Field.PINNED -> headers.add("Pinned")
                Field.NOTE -> headers.add("Note")
                Field.WEBSITES ->
                    for (i in 1..webCols) headers.add("Website $i")
                Field.GROUPS -> headers.add("Groups")
                Field.TAGS -> headers.add("Tags")
                Field.STARRED -> headers.add("Starred")
                Field.CUSTOM_FIELDS -> headers.add("Custom Fields")
            }
        }

        val sb = StringBuilder()
        sb.append('\uFEFF')
        sb.append(headers.joinToString(",") { escape(it) }).append("\r\n")
        for (row in rows) {
            val cells = ArrayList<String>()
            for (field in chosen) {
                when (field) {
                    Field.NAME -> cells.add(row.name)
                    Field.NICKNAME -> cells.add(row.nickname)
                    Field.PHONES -> for (i in 0 until phoneCols) {
                        cells.add(row.phones.getOrElse(i) { "" })
                    }
                    Field.EMAILS -> for (i in 0 until emailCols) {
                        cells.add(row.emails.getOrElse(i) { "" })
                    }
                    Field.BIRTHDAY -> cells.add(row.birthday)
                    Field.COMPANY -> cells.add(row.company)
                    Field.JOB_TITLE -> cells.add(row.jobTitle)
                    Field.DEPARTMENT -> cells.add(row.department)
                    Field.ADDRESS -> cells.add(row.address)
                    Field.STREET -> cells.add(row.street)
                    Field.CITY -> cells.add(row.city)
                    Field.COUNTRY -> cells.add(row.country)
                    Field.POSTAL_CODE -> cells.add(row.postalCode)
                    Field.MAP_LINK -> cells.add(row.mapLink)
                    Field.PINNED -> cells.add(if (row.pinned) "TRUE" else "FALSE")
                    Field.NOTE -> cells.add(row.note)
                    Field.WEBSITES -> for (i in 0 until webCols) {
                        cells.add(row.websites.getOrElse(i) { "" })
                    }
                    Field.GROUPS -> cells.add(row.groups.joinToString(" | "))
                    Field.TAGS -> cells.add(row.tags.joinToString(" | "))
                    Field.STARRED -> cells.add(if (row.starred) "TRUE" else "FALSE")
                    Field.CUSTOM_FIELDS -> cells.add(
                        row.customFields.joinToString(" | ") { (label, value) ->
                            "$label: $value"
                        }
                    )
                }
            }
            sb.append(cells.joinToString(",") { escape(it) }).append("\r\n")
        }
        return sb.toString()
    }

    private fun escape(cell: String): String =
        if (cell.any { it == ',' || it == '"' || it == '\n' || it == '\r' } ||
            cell != cell.trim()
        ) {
            "\"" + cell.replace("\"", "\"\"") + "\""
        } else {
            cell
        }

    // ---- Import parsing --------------------------------------------------

    private enum class Column {
        NAME, FIRST_NAME, MIDDLE_NAME, LAST_NAME, PREFIX, SUFFIX, NICKNAME,
        PHONE, EMAIL, BIRTHDAY, COMPANY, JOB_TITLE, DEPARTMENT, ADDRESS,
        STREET, CITY, COUNTRY, POSTAL_CODE, MAP_LINK, PINNED, NOTE, WEBSITE,
        GROUPS, TAGS, STARRED, CUSTOM_FIELDS, CUSTOM_SINGLE, IGNORED, UNKNOWN
    }

    private data class Record(
        val cells: List<String>,
        val startLine: Int,
        val unterminatedQuote: Boolean = false
    )

    /**
     * Parse [text] (BOM tolerated, comma/semicolon/tab delimiter detected
     * from the header). A header row is required: without recognised
     * columns every data row comes back as a bad row and the headers are
     * listed as unknown, so the UI can say exactly what is wrong.
     */
    fun parse(text: String): ParseResult {
        val clean = text.removePrefix("\uFEFF")
        if (clean.isBlank()) return ParseResult()
        val delimiter = detectDelimiter(clean)
        // Blank lines (one empty cell) are skipped; a row of delimiters
        // with no values is a bad row and must be shown, not dropped.
        val records = splitRecords(clean, delimiter)
            .filter { rec ->
                rec.cells.size > 1 || rec.cells.any { it.isNotBlank() }
            }
        if (records.isEmpty()) return ParseResult()

        val headerRecord = records.first()
        val headers = headerRecord.cells.map { it.trim().removePrefix("\uFEFF") }
        val columns = headers.map { classify(it) }
        val unknown = headers.filterIndexed { i, _ -> columns[i] == Column.UNKNOWN }
        val ignored = headers.filterIndexed { i, _ -> columns[i] == Column.IGNORED }
        val hasIdentity = columns.any {
            it == Column.NAME || it == Column.FIRST_NAME ||
                it == Column.PHONE || it == Column.EMAIL
        }

        val rows = ArrayList<Row>()
        val bad = ArrayList<BadRow>()
        for (record in records.drop(1)) {
            val preview = record.cells.joinToString(" | ")
                .replace("\n", " ").take(160)
            when {
                record.unterminatedQuote -> bad.add(
                    BadRow(record.startLine, BadReason.UNTERMINATED_QUOTE, preview)
                )
                !hasIdentity -> bad.add(
                    BadRow(record.startLine, BadReason.NO_RECOGNIZED_COLUMNS, preview)
                )
                record.cells.size > headers.size &&
                    record.cells.drop(headers.size).any { it.isNotBlank() } ->
                    bad.add(BadRow(record.startLine, BadReason.COLUMN_COUNT, preview))
                else -> {
                    val built = buildRow(record, headers, columns)
                    if (built.second != null) {
                        bad.add(BadRow(record.startLine, built.second!!, preview))
                    } else {
                        rows.add(built.first!!)
                    }
                }
            }
        }
        return ParseResult(rows, bad, unknown, ignored, headers)
    }

    private fun buildRow(
        record: Record,
        headers: List<String>,
        columns: List<Column>
    ): Pair<Row?, BadReason?> {
        fun values(kind: Column): List<String> =
            record.cells.mapIndexedNotNull { i, cell ->
                if (columns.getOrNull(i) == kind && cell.isNotBlank()) {
                    cell.trim()
                } else {
                    null
                }
            }

        fun first(kind: Column): String = values(kind).firstOrNull() ?: ""

        val name = first(Column.NAME).ifBlank {
            listOf(
                first(Column.PREFIX), first(Column.FIRST_NAME),
                first(Column.MIDDLE_NAME), first(Column.LAST_NAME),
                first(Column.SUFFIX)
            ).filter { it.isNotBlank() }.joinToString(" ")
        }
        val phones = values(Column.PHONE)
            .flatMap { splitMulti(it) }
            .map { cleanPhone(it) }
            .filter { it.isNotBlank() }
            .distinctBy { Phones.normalize(it) }
        val emails = values(Column.EMAIL)
            .flatMap { splitMulti(it, commas = true) }
            .map { it.trim().removePrefix("'") }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
        val nickname = first(Column.NICKNAME)

        if (name.isBlank() && nickname.isBlank() &&
            phones.isEmpty() && emails.isEmpty()
        ) {
            return null to BadReason.NO_IDENTITY
        }
        if (phones.any { Phones.digits(it).length < 3 }) {
            return null to BadReason.INVALID_PHONE
        }
        if (emails.any { !EMAIL_REGEX.matches(it) }) {
            return null to BadReason.INVALID_EMAIL
        }
        val birthdayRaw = first(Column.BIRTHDAY)
        val birthday = if (birthdayRaw.isBlank()) {
            ""
        } else {
            normalizeBirthday(birthdayRaw)
                ?: return null to BadReason.INVALID_BIRTHDAY
        }

        val custom = ArrayList<Pair<String, String>>()
        for (cell in values(Column.CUSTOM_FIELDS)) {
            for (part in cell.split('|')) {
                val item = part.trim()
                if (item.isBlank()) continue
                val sep = item.indexOfFirst { it == ':' || it == '=' }
                if (sep > 0) {
                    custom.add(
                        item.substring(0, sep).trim() to
                            item.substring(sep + 1).trim()
                    )
                } else {
                    custom.add("Custom" to item)
                }
            }
        }
        // Single-value columns Lephono keeps as custom fields (anniversary,
        // department, …) so their data is preserved, not dropped.
        record.cells.forEachIndexed { i, cell ->
            if (columns.getOrNull(i) == Column.CUSTOM_SINGLE &&
                cell.isNotBlank()
            ) {
                custom.add(headers[i] to cell.trim())
            }
        }

        return Row(
            rowNumber = record.startLine,
            name = name,
            nickname = nickname,
            phones = phones,
            emails = emails,
            birthday = birthday,
            company = first(Column.COMPANY),
            jobTitle = first(Column.JOB_TITLE),
            department = first(Column.DEPARTMENT),
            address = values(Column.ADDRESS).joinToString(", "),
            street = first(Column.STREET),
            city = first(Column.CITY),
            country = first(Column.COUNTRY),
            postalCode = first(Column.POSTAL_CODE),
            mapLink = first(Column.MAP_LINK),
            pinned = values(Column.PINNED).any { parseBoolean(it) },
            note = values(Column.NOTE).joinToString("\n"),
            websites = values(Column.WEBSITE)
                .flatMap { splitMulti(it) }
                .filter { it.isNotBlank() }
                .distinct(),
            groups = values(Column.GROUPS)
                .flatMap { splitMulti(it.replace(":::", "|")) }
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase() },
            tags = values(Column.TAGS)
                .flatMap { splitMulti(it) }
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase() },
            starred = values(Column.STARRED).any { parseBoolean(it) },
            customFields = custom.distinct()
        ) to null
    }

    private val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

    private fun splitMulti(cell: String, commas: Boolean = false): List<String> =
        cell.split(';', '|', '\n', *(if (commas) charArrayOf(',') else charArrayOf()))
            .map { it.trim() }
            .filter { it.isNotBlank() }

    /** Undo Excel text guards: leading apostrophe or ="…" formula wrapper. */
    private fun cleanPhone(raw: String): String {
        var value = raw.trim()
        if (value.startsWith("=\"") && value.endsWith("\"") && value.length > 3) {
            value = value.substring(2, value.length - 1)
        }
        return value.removePrefix("'").trim()
    }

    private fun parseBoolean(raw: String): Boolean =
        raw.trim().lowercase() in setOf(
            "true", "yes", "1", "y", "نعم", "ja", "★", "*"
        )

    /**
     * Normalise a birthday to YYYY-MM-DD or --MM-DD. Slash dates are read
     * day-first (the owner's locale); dotted dates likewise. Null when the
     * value is not a real date.
     */
    fun normalizeBirthday(raw: String): String? {
        val value = raw.trim()
        fun valid(year: Int?, month: Int, day: Int): String? {
            if (month !in 1..12 || day !in 1..31) return null
            val maxDay = when (month) {
                2 -> if (year == null || isLeap(year)) 29 else 28
                4, 6, 9, 11 -> 30
                else -> 31
            }
            if (day > maxDay) return null
            val mm = month.toString().padStart(2, '0')
            val dd = day.toString().padStart(2, '0')
            return if (year == null) "--$mm-$dd"
            else "${year.toString().padStart(4, '0')}-$mm-$dd"
        }
        Regex("^(\\d{4})[-/](\\d{1,2})[-/](\\d{1,2})$").matchEntire(value)
            ?.let {
                return valid(
                    it.groupValues[1].toInt(),
                    it.groupValues[2].toInt(),
                    it.groupValues[3].toInt()
                )
            }
        Regex("^--(\\d{1,2})-(\\d{1,2})$").matchEntire(value)?.let {
            return valid(null, it.groupValues[1].toInt(), it.groupValues[2].toInt())
        }
        Regex("^(\\d{1,2})[/.](\\d{1,2})[/.](\\d{4})$").matchEntire(value)
            ?.let {
                return valid(
                    it.groupValues[3].toInt(),
                    it.groupValues[2].toInt(),
                    it.groupValues[1].toInt()
                )
            }
        Regex("^(\\d{1,2})[/.](\\d{1,2})$").matchEntire(value)?.let {
            return valid(null, it.groupValues[2].toInt(), it.groupValues[1].toInt())
        }
        return null
    }

    private fun isLeap(year: Int): Boolean =
        year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)

    // ---- Header classification -------------------------------------------

    private fun normalizeHeader(header: String): String =
        header.trim().removePrefix("\uFEFF").lowercase()
            .replace('_', ' ').replace('-', ' ')
            .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun classify(header: String): Column {
        val normalized = normalizeHeader(header)
        if (normalized.isBlank()) return Column.UNKNOWN
        // Google-style "Phone 1 - Value" / "E-mail 1 - Type": the suffix
        // decides value vs metadata; the number is just an index.
        var base = normalized
        var isType = false
        for (suffix in listOf(" value", " formatted")) {
            if (base.endsWith(suffix)) base = base.removeSuffix(suffix).trim()
        }
        if (base.endsWith(" type")) {
            isType = true
            base = base.removeSuffix(" type").trim()
        }
        // "Address 1 - Street" -> "address street" (item 5 parts).
        base = base.replace(Regex("\\s+\\d+\\s+"), " ")
            .replace(Regex("\\s*\\d+$"), "").trim()
        if (isType) return Column.IGNORED
        return ALIASES[base] ?: Column.UNKNOWN
    }

    private val ALIASES: Map<String, Column> = buildMap {
        fun put(kind: Column, vararg names: String) {
            for (name in names) put(normalizeHeader(name), kind)
        }
        put(
            Column.NAME, "Name", "Full Name", "Display Name", "Contact Name",
            "الاسم", "اسم", "الاسم الكامل", "Vollständiger Name", "Kontaktname"
        )
        put(
            Column.FIRST_NAME, "First Name", "Given Name", "الاسم الأول",
            "Vorname"
        )
        put(Column.MIDDLE_NAME, "Middle Name", "الاسم الأوسط", "Zweiter Vorname")
        put(
            Column.LAST_NAME, "Last Name", "Family Name", "Surname",
            "اسم العائلة", "اللقب", "Nachname", "Familienname"
        )
        put(Column.PREFIX, "Name Prefix", "Prefix", "بادئة الاسم", "Namenspräfix")
        put(Column.SUFFIX, "Name Suffix", "Suffix", "لاحقة الاسم", "Namenssuffix")
        put(Column.NICKNAME, "Nickname", "الكنية", "اسم الشهرة", "Spitzname")
        put(
            Column.PHONE, "Phone", "Telephone", "Mobile", "Mobile Phone",
            "Cell", "Cell Phone", "Home Phone", "Work Phone", "Number",
            "Phone Number", "رقم الهاتف", "الهاتف", "الجوال", "الموبايل",
            "رقم الجوال", "Telefon", "Mobil", "Handy", "Handynummer",
            "Telefonnummer", "Rufnummer"
        )
        put(
            Column.EMAIL, "Email", "E-mail", "Mail", "Email Address",
            "E-mail Address", "البريد الإلكتروني", "الإيميل", "البريد",
            "E-Mail-Adresse"
        )
        put(
            Column.BIRTHDAY, "Birthday", "Birthdate", "Date of Birth", "DOB",
            "تاريخ الميلاد", "الميلاد", "Geburtstag", "Geburtsdatum"
        )
        put(
            Column.COMPANY, "Company", "Organization", "Organisation", "Org",
            "Organization Name", "الشركة", "المؤسسة", "جهة العمل", "Firma",
            "Unternehmen"
        )
        put(
            Column.JOB_TITLE, "Job Title", "Title", "Occupation", "Position",
            "Organization Title", "المسمى الوظيفي", "الوظيفة", "Beruf",
            "Position", "Titel"
        )
        put(
            Column.ADDRESS, "Address", "Home Address", "Work Address",
            "العنوان", "Adresse", "Anschrift"
        )
        // Item 5 structured address/job parts (Google CSV uses
        // "Address 1 - Street" etc.; classify strips the index and the
        // "Address" prefix is aliased here in full).
        put(
            Column.DEPARTMENT, "Department", "Organization Department",
            "القسم", "Abteilung"
        )
        put(
            Column.STREET, "Street", "Street Address", "Address Street",
            "الشارع", "Straße", "Strasse"
        )
        put(Column.CITY, "City", "Address City", "المدينة", "Stadt", "Ort")
        put(
            Column.COUNTRY, "Country", "Address Country", "الدولة",
            "البلد", "Land"
        )
        put(
            Column.POSTAL_CODE, "Postal Code", "Postcode", "ZIP",
            "Zip Code", "Address Postal Code", "الرمز البريدي", "PLZ",
            "Postleitzahl"
        )
        put(Column.MAP_LINK, "Map Link", "Maps Link", "رابط الخريطة")
        put(Column.PINNED, "Pinned", "Pin", "مثبت", "Angeheftet")
        put(Column.NOTE, "Note", "Notes", "ملاحظات", "ملحوظة", "Notiz", "Notizen")
        put(
            Column.WEBSITE, "Website", "Web Site", "URL", "Web", "الموقع",
            "رابط", "الموقع الإلكتروني", "Webseite", "Homepage"
        )
        put(
            Column.GROUPS, "Groups", "Group", "Labels", "Label", "المجموعات",
            "المجموعة", "Gruppen", "Gruppe"
        )
        put(
            Column.TAGS, "Tags", "Tag", "Categories", "Category", "الوسوم",
            "وسم", "Schlagwörter", "Kategorien"
        )
        put(
            Column.STARRED, "Starred", "Favorite", "Favourite", "مفضل",
            "المفضلة", "Favorit"
        )
        put(
            Column.CUSTOM_FIELDS, "Custom Fields", "Custom Field",
            "حقول مخصصة", "حقل مخصص", "Benutzerdefinierte Felder"
        )
        // Kept as custom fields rather than dropped.
        put(
            Column.CUSTOM_SINGLE, "Anniversary", "Gender", "Jahrestag"
        )
        // Recognised metadata with no importable contact value.
        put(
            Column.IGNORED, "Phonetic First Name", "Phonetic Middle Name",
            "Phonetic Last Name", "File As", "Photo", "Relation", "Event",
            "IM", "SIP", "Directory Server", "Mileage", "Hobby",
            "Sensitivity", "Priority", "Subject", "Keywords", "Location",
            "Language", "Initials", "Billing Information", "State"
        )
    }

    // ---- Delimiter + record splitting ------------------------------------

    private fun detectDelimiter(text: String): Char {
        val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() } ?: ""
        var inQuotes = false
        val counts = HashMap<Char, Int>()
        for (c in firstLine) {
            when {
                c == '"' -> inQuotes = !inQuotes
                !inQuotes && (c == ',' || c == ';' || c == '\t') ->
                    counts[c] = (counts[c] ?: 0) + 1
            }
        }
        return counts.maxByOrNull { it.value }?.key ?: ','
    }

    private fun splitRecords(text: String, delimiter: Char): List<Record> {
        val records = ArrayList<Record>()
        var cells = ArrayList<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var fieldQuoted = false
        var line = 1
        var recordStart = 1
        var i = 0

        fun endCell() {
            cells.add(cell.toString())
            cell.setLength(0)
            fieldQuoted = false
        }

        fun endRecord(unterminated: Boolean = false) {
            endCell()
            records.add(Record(cells, recordStart, unterminated))
            cells = ArrayList()
        }

        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                when {
                    c == '"' && i + 1 < text.length && text[i + 1] == '"' -> {
                        cell.append('"')
                        i++
                    }
                    c == '"' -> inQuotes = false
                    else -> {
                        if (c == '\n') line++
                        cell.append(c)
                    }
                }
            } else {
                when {
                    c == '"' && cell.isBlank() && !fieldQuoted -> {
                        // Opening quote; drop any padding before it.
                        cell.setLength(0)
                        inQuotes = true
                        fieldQuoted = true
                    }
                    c == delimiter -> endCell()
                    c == '\r' -> {
                        // CRLF or lone CR: one record break either way.
                        if (i + 1 < text.length && text[i + 1] == '\n') i++
                        line++
                        endRecord()
                        recordStart = line
                    }
                    c == '\n' -> {
                        line++
                        endRecord()
                        recordStart = line
                    }
                    else -> cell.append(c)
                }
            }
            i++
        }
        if (inQuotes) {
            endRecord(unterminated = true)
        } else if (cell.isNotEmpty() || cells.isNotEmpty()) {
            endRecord()
        }
        return records
    }

    // ---- Duplicate detection + merge fields ------------------------------

    /** An existing contact the preview can match rows against. */
    data class Existing(val key: String, val row: Row)

    private fun duplicateReasons(
        imported: Row,
        existing: Row
    ): Set<DuplicateReason> {
        val reasons = LinkedHashSet<DuplicateReason>()
        val existingNumbers = existing.phones
            .map { Phones.normalize(it) }.filter { it.isNotEmpty() }.toSet()
        if (imported.phones.any { Phones.normalize(it) in existingNumbers }) {
            reasons.add(DuplicateReason.SAME_PHONE)
        }
        if (imported.emails.any { email ->
                existing.emails.any { it.equals(email, ignoreCase = true) }
            }
        ) {
            reasons.add(DuplicateReason.SAME_EMAIL)
        }
        // Same name alone is only a duplicate when one side has no number
        // to tell two same-named people apart (existing VCF rule).
        if (imported.name.isNotBlank() &&
            imported.name.equals(existing.name, ignoreCase = true) &&
            (imported.phones.isEmpty() || existing.phones.isEmpty())
        ) {
            reasons.add(DuplicateReason.SAME_NAME)
        }
        return reasons
    }

    /**
     * Mark each row that duplicates an existing contact or an earlier row
     * in the same file, with the reason. Phone/email matches outrank
     * name-only matches; existing contacts outrank earlier file rows.
     */
    fun annotate(rows: List<Row>, existing: List<Existing>): List<AnnotatedRow> {
        val out = ArrayList<AnnotatedRow>()
        for (row in rows) {
            var best: Duplicate? = null
            var bestScore = -1
            fun consider(candidate: Duplicate) {
                val score = when {
                    DuplicateReason.SAME_PHONE in candidate.reasons -> 3
                    DuplicateReason.SAME_EMAIL in candidate.reasons -> 2
                    else -> 1
                } + if (candidate.existingKey != null) 10 else 0
                if (score > bestScore) {
                    bestScore = score
                    best = candidate
                }
            }
            for (contact in existing) {
                val reasons = duplicateReasons(row, contact.row)
                if (reasons.isNotEmpty()) {
                    consider(
                        Duplicate(
                            existingKey = contact.key,
                            earlierRowNumber = 0,
                            existingName = contact.row.displayName,
                            reasons = reasons,
                            existingRow = contact.row
                        )
                    )
                }
            }
            for (earlier in out) {
                val reasons = duplicateReasons(row, earlier.row)
                if (reasons.isNotEmpty()) {
                    consider(
                        Duplicate(
                            existingKey = null,
                            earlierRowNumber = earlier.row.rowNumber,
                            existingName = earlier.row.displayName,
                            reasons = reasons,
                            existingRow = earlier.row
                        )
                    )
                }
            }
            out.add(AnnotatedRow(row, best))
        }
        return out
    }

    /**
     * Fields a merge could take from [imported]: imported value present and
     * either different from, or adding to, what [existing] already has.
     * Existing values are never removed by a merge.
     */
    fun availableMergeFields(imported: Row, existing: Row): List<Field> {
        val out = ArrayList<Field>()
        fun scalar(field: Field, importedValue: String, existingValue: String) {
            if (importedValue.isNotBlank() &&
                !importedValue.equals(existingValue, ignoreCase = true)
            ) {
                out.add(field)
            }
        }
        scalar(Field.NAME, imported.name, existing.name)
        scalar(Field.NICKNAME, imported.nickname, existing.nickname)
        val existingNumbers = existing.phones
            .map { Phones.normalize(it) }.toSet()
        if (imported.phones.any { Phones.normalize(it) !in existingNumbers }) {
            out.add(Field.PHONES)
        }
        if (imported.emails.any { email ->
                existing.emails.none { it.equals(email, ignoreCase = true) }
            }
        ) {
            out.add(Field.EMAILS)
        }
        scalar(Field.BIRTHDAY, imported.birthday, existing.birthday)
        scalar(Field.COMPANY, imported.company, existing.company)
        scalar(Field.JOB_TITLE, imported.jobTitle, existing.jobTitle)
        scalar(Field.DEPARTMENT, imported.department, existing.department)
        scalar(Field.ADDRESS, imported.address, existing.address)
        scalar(Field.STREET, imported.street, existing.street)
        scalar(Field.CITY, imported.city, existing.city)
        scalar(Field.COUNTRY, imported.country, existing.country)
        scalar(Field.POSTAL_CODE, imported.postalCode, existing.postalCode)
        scalar(Field.MAP_LINK, imported.mapLink, existing.mapLink)
        if (imported.pinned && !existing.pinned) out.add(Field.PINNED)
        if (imported.note.isNotBlank() &&
            !existing.note.contains(imported.note)
        ) {
            out.add(Field.NOTE)
        }
        if (imported.websites.any { it !in existing.websites }) {
            out.add(Field.WEBSITES)
        }
        if (imported.groups.any { group ->
                existing.groups.none { it.equals(group, ignoreCase = true) }
            }
        ) {
            out.add(Field.GROUPS)
        }
        if (imported.tags.any { tag ->
                existing.tags.none { it.equals(tag, ignoreCase = true) }
            }
        ) {
            out.add(Field.TAGS)
        }
        if (imported.starred && !existing.starred) out.add(Field.STARRED)
        if (imported.customFields.any { it !in existing.customFields }) {
            out.add(Field.CUSTOM_FIELDS)
        }
        return out
    }

    /**
     * Safe merge defaults: additive fields (new numbers, emails, links,
     * groups, tags, custom fields, note, star) and scalars only where the
     * existing contact has nothing. A differing existing name/company/etc.
     * is kept unless the user explicitly ticks the field.
     */
    fun defaultMergeFields(imported: Row, existing: Row): Set<Field> {
        val additive = setOf(
            Field.PHONES, Field.EMAILS, Field.NOTE, Field.WEBSITES,
            Field.GROUPS, Field.TAGS, Field.STARRED, Field.CUSTOM_FIELDS,
            Field.PINNED
        )
        return availableMergeFields(imported, existing).filter { field ->
            field in additive || when (field) {
                Field.NAME -> existing.name.isBlank()
                Field.NICKNAME -> existing.nickname.isBlank()
                Field.BIRTHDAY -> existing.birthday.isBlank()
                Field.COMPANY -> existing.company.isBlank()
                Field.JOB_TITLE -> existing.jobTitle.isBlank()
                Field.DEPARTMENT -> existing.department.isBlank()
                Field.ADDRESS -> existing.address.isBlank()
                Field.STREET -> existing.street.isBlank()
                Field.CITY -> existing.city.isBlank()
                Field.COUNTRY -> existing.country.isBlank()
                Field.POSTAL_CODE -> existing.postalCode.isBlank()
                Field.MAP_LINK -> existing.mapLink.isBlank()
                else -> false
            }
        }.toSet()
    }
}
