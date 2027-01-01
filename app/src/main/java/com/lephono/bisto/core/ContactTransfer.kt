package com.lephono.bisto.core

/**
 * Pure import/export logic (1.9.23 item 8): which file types Lephono
 * actually supports, content validation for every route a file can
 * arrive by, combinable selection (all / groups / tags / individuals
 * are unioned, never mutually exclusive), duplicate classification
 * (reusing [ContactCsv.annotate], which itself follows the same
 * phone/email/name rules as [ContactImportMatch]) and honest outcome
 * classification. No Android imports: unit-testable.
 *
 * Tags in this app are per-field: a tag pins to one phone number or
 * one email address ([TagRef.kind]/[TagRef.value]), with a
 * contact-level assignment beside it. A contact therefore matches a
 * tag filter when the tag is pinned to ANY of its fields; a legacy
 * assignment with no field pin also matches, so old data is never
 * silently excluded from an export it belongs in.
 */
object ContactTransfer {

    enum class Format { VCF, CSV, BACKUP_JSON }

    /**
     * MIME types the import picker is filtered to: exactly the formats
     * with a real parser behind them. Deliberately no wildcard and no
     * text/plain / application/octet-stream — those made every file on
     * the device (photos, PDFs, zips) look importable. A provider that
     * mislabels a supported file is handled by content validation on
     * the routes that can still deliver one, not by widening the picker.
     */
    val VCF_MIMES: Array<String> = arrayOf(
        "text/x-vcard", "text/vcard", "text/directory"
    )
    val CSV_MIMES: Array<String> = arrayOf(
        "text/csv", "text/comma-separated-values", "text/x-csv",
        "application/csv", "text/tab-separated-values",
        // Excel-labelled CSV is still CSV text; the parser decides.
        "application/vnd.ms-excel"
    )
    val BACKUP_MIMES: Array<String> = arrayOf(
        "application/json", "text/json"
    )
    val IMPORT_MIMES: Array<String> =
        (VCF_MIMES + CSV_MIMES + BACKUP_MIMES).distinct().toTypedArray()

    fun mimeFor(format: Format): String = when (format) {
        Format.VCF -> "text/x-vcard"
        Format.CSV -> "text/csv"
        Format.BACKUP_JSON -> "application/json"
    }

    fun extensionFor(format: Format): String = when (format) {
        Format.VCF -> "vcf"
        Format.CSV -> "csv"
        Format.BACKUP_JSON -> "json"
    }

    fun formatForMime(rawMime: String?): Format? {
        val mime = rawMime?.substringBefore(';')?.trim()?.lowercase()
            .orEmpty()
        return when {
            mime in VCF_MIMES -> Format.VCF
            mime in CSV_MIMES -> Format.CSV
            mime in BACKUP_MIMES -> Format.BACKUP_JSON
            else -> null
        }
    }

    fun formatForName(name: String?): Format? =
        when (name?.substringAfterLast('.', "")?.lowercase()) {
            "vcf", "vcard" -> Format.VCF
            "csv", "tsv" -> Format.CSV
            "json" -> Format.BACKUP_JSON
            else -> null
        }

    /** Extensions that are never a contact file, whatever the content. */
    private val UNSUPPORTED_EXTENSIONS = setOf(
        "png", "jpg", "jpeg", "gif", "webp", "bmp", "heic", "pdf",
        "zip", "rar", "7z", "tar", "gz", "doc", "docx", "xls", "xlsx",
        "ppt", "pptx", "mp3", "wav", "ogg", "mp4", "mkv", "mov", "apk",
        "exe", "bin", "db", "sqlite"
    )

    /** MIME families that are never a contact file. */
    private fun isUnsupportedMime(rawMime: String?): Boolean {
        val mime = rawMime?.substringBefore(';')?.trim()?.lowercase()
            .orEmpty()
        if (mime.isEmpty()) return false
        if (formatForMime(mime) != null) return false
        // Generic labels providers use for anything: content decides.
        if (mime == "text/plain" || mime == "application/octet-stream" ||
            mime == "application/x-unknown" || mime == "*/*"
        ) {
            return false
        }
        return mime.startsWith("image/") || mime.startsWith("audio/") ||
            mime.startsWith("video/") || mime.startsWith("font/") ||
            mime in setOf(
                "application/pdf", "application/zip",
                "application/x-zip-compressed", "application/msword",
                "application/vnd.openxmlformats-officedocument." +
                    "spreadsheetml.sheet",
                "application/vnd.openxmlformats-officedocument." +
                    "wordprocessingml.document",
                "application/vnd.android.package-archive"
            )
    }

    private val CSV_HEADER_TOKENS = setOf(
        "name", "first name", "last name", "given name", "family name",
        "phone", "phone 1", "mobile", "telephone", "email", "e-mail",
        "email 1", "nickname", "company", "birthday", "groups", "tags",
        "الاسم", "الهاتف", "البريد", "name ", "vorname", "nachname",
        "telefon", "handy"
    )

    /**
     * What the content actually is, ignoring labels. Null when it is
     * none of the supported formats (a photo renamed .vcf, a random
     * text file, another app's JSON, ...).
     */
    fun sniff(text: String): Format? {
        val clean = text.removePrefix("\uFEFF")
        if (clean.isBlank()) return null
        val upper = clean.uppercase()
        if (upper.contains("BEGIN:VCARD")) return Format.VCF
        val trimmed = clean.trimStart()
        if (trimmed.startsWith("{") &&
            Regex("\"format\"\\s*:\\s*\"lephono-backup\"")
                .containsMatchIn(clean)
        ) {
            return Format.BACKUP_JSON
        }
        // CSV: a header line with a delimiter and a recognised column.
        val firstLine = clean.lineSequence()
            .firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        if (firstLine.any { it == ',' || it == ';' || it == '\t' }) {
            val cells = firstLine.split(',', ';', '\t')
                .map { it.trim().trim('"').lowercase() }
            if (cells.any { cell ->
                    cell in CSV_HEADER_TOKENS ||
                        cell.startsWith("phone") || cell.startsWith("email") ||
                        cell.startsWith("e-mail")
                }
            ) {
                return Format.CSV
            }
        }
        return null
    }

    enum class Reject {
        EMPTY, UNRECOGNIZED_CONTENT, UNSUPPORTED_TYPE, CONTENT_MISMATCH
    }

    sealed class Validation {
        data class Accepted(val format: Format) : Validation()
        data class Rejected(
            val reason: Reject,
            val detected: Format? = null
        ) : Validation()
    }

    /**
     * Validate a file arriving by any route (filtered picker or a
     * route that could not filter). Content is
     * authoritative among supported formats — a .vcf-named CSV is
     * imported as CSV and the summary says so — but a file labelled as
     * a photo/PDF/spreadsheet is refused outright, and content that is
     * no supported format is refused however it is labelled. Nothing
     * is ever handed to a parser on trust.
     */
    fun validate(
        mime: String?,
        displayName: String?,
        text: String,
        expected: Set<Format> = Format.values().toSet()
    ): Validation {
        if (text.removePrefix("\uFEFF").isBlank()) {
            return Validation.Rejected(Reject.EMPTY)
        }
        val ext = displayName?.substringAfterLast('.', "")
            ?.lowercase().orEmpty()
        if (ext in UNSUPPORTED_EXTENSIONS || isUnsupportedMime(mime)) {
            return Validation.Rejected(
                Reject.UNSUPPORTED_TYPE, sniff(text)
            )
        }
        val detected = sniff(text)
            ?: return Validation.Rejected(Reject.UNRECOGNIZED_CONTENT)
        if (detected !in expected) {
            return Validation.Rejected(Reject.CONTENT_MISMATCH, detected)
        }
        return Validation.Accepted(detected)
    }

    // ---- Combinable selection ------------------------------------------

    /** One tag as carried by a contact / candidate, per-field aware. */
    data class TagRef(
        val name: String,
        val category: String = TagDefs.GENERAL,
        /** "phone" / "email" when pinned to a field, else null. */
        val kind: String? = null,
        /** The field value it is pinned to ("" when [kind] is null). */
        val value: String = "",
        /** Definition belongs to one contact only (backup JSON). */
        val local: Boolean = false,
        /** Definition id in the source file, when it has one. */
        val sourceId: String = ""
    ) {
        /** Selection identity: category + name, case-insensitive. */
        val labelKey: String
            get() = TagDefs.key(category, name)
    }

    /**
     * An exportable contact reduced to what selection needs.
     * [fieldTagIds] are tags pinned to any of its fields;
     * [assignedTagIds] are contact-level assignments (legacy/general).
     */
    data class ContactRef(
        val key: String,
        val groupKeys: Set<String> = emptySet(),
        val fieldTagIds: Set<String> = emptySet(),
        val assignedTagIds: Set<String> = emptySet()
    ) {
        val tagIds: Set<String> get() = fieldTagIds + assignedTagIds
    }

    /**
     * Export selection. Every part is optional and they combine by
     * union: all contacts, plus members of the chosen groups, plus
     * contacts carrying a chosen tag on any field, plus individually
     * ticked contacts. An empty selection selects nothing (it never
     * silently means "all").
     */
    data class ExportSelection(
        val all: Boolean = false,
        val groupKeys: Set<String> = emptySet(),
        val tagIds: Set<String> = emptySet(),
        val individualKeys: Set<String> = emptySet()
    ) {
        val isEmpty: Boolean
            get() = !all && groupKeys.isEmpty() && tagIds.isEmpty() &&
                individualKeys.isEmpty()
    }

    /** Keys [selection] resolves to, in [refs] order, de-duplicated. */
    fun resolveExport(
        refs: List<ContactRef>,
        selection: ExportSelection
    ): List<String> {
        if (selection.all) return refs.map { it.key }
        return refs.filter { ref ->
            ref.key in selection.individualKeys ||
                ref.groupKeys.any { it in selection.groupKeys } ||
                ref.tagIds.any { it in selection.tagIds }
        }.map { it.key }
    }

    /** One importable contact from a file, whatever the format was. */
    data class Candidate(
        val index: Int,
        val name: String,
        val numbers: List<String> = emptyList(),
        val emails: List<String> = emptyList(),
        val groups: List<String> = emptyList(),
        val tags: List<TagRef> = emptyList(),
        /** Lookup key on the exporting device (backup JSON), if any. */
        val sourceKey: String = "",
        val starred: Boolean = false,
        val birthday: String = "",
        val note: String = "",
        val company: String = "",
        val nickname: String = "",
        val jobTitle: String = "",
        val address: String = "",
        // 1.9.28 structured job/address parts + Lephono-local extras.
        val department: String = "",
        val street: String = "",
        val city: String = "",
        val country: String = "",
        val postalCode: String = "",
        val mapLink: String = "",
        val pinned: Boolean = false,
        val urls: List<String> = emptyList(),
        val customFields: List<Pair<String, String>> = emptyList()
    ) {
        val displayName: String
            get() = name.ifBlank { nickname }
                .ifBlank { numbers.firstOrNull() ?: "" }
                .ifBlank { emails.firstOrNull() ?: "" }
    }

    /**
     * Import selection, same union rule as export: all candidates,
     * plus candidates in a chosen group, plus candidates carrying a
     * chosen tag, plus individually ticked candidates. Group/tag
     * labels are matched case-insensitively ([TagRef.labelKey] for
     * tags, lower-cased title for groups).
     */
    data class ImportSelection(
        val all: Boolean = false,
        val groupLabels: Set<String> = emptySet(),
        val tagLabelKeys: Set<String> = emptySet(),
        val indices: Set<Int> = emptySet()
    )

    fun groupLabelKey(title: String): String = title.trim().lowercase()

    fun resolveImport(
        candidates: List<Candidate>,
        selection: ImportSelection
    ): List<Int> {
        if (selection.all) return candidates.map { it.index }
        return candidates.filter { candidate ->
            candidate.index in selection.indices ||
                candidate.groups.any {
                    groupLabelKey(it) in selection.groupLabels
                } ||
                candidate.tags.any { it.labelKey in selection.tagLabelKeys }
        }.map { it.index }
    }

    // ---- Duplicates ------------------------------------------------------

    enum class DuplicateClass { NEW, DUPLICATE_EXISTING, DUPLICATE_IN_FILE }

    data class Classified(
        val index: Int,
        val classification: DuplicateClass,
        /** Existing contact's lookup key, for DUPLICATE_EXISTING. */
        val existingKey: String? = null,
        val existingName: String = "",
        /** Earlier candidate index, for DUPLICATE_IN_FILE. */
        val earlierIndex: Int = -1,
        val reasons: Set<ContactCsv.DuplicateReason> = emptySet()
    )

    data class ExistingRef(
        val key: String,
        val name: String,
        val numbers: List<String>,
        val emails: List<String>
    )

    /**
     * Classify every candidate against existing contacts and earlier
     * candidates in the same file, reusing [ContactCsv.annotate]'s
     * phone/email/name rules so every import route agrees on what a
     * duplicate is. Classification never writes or overwrites.
     */
    fun classify(
        candidates: List<Candidate>,
        existing: List<ExistingRef>
    ): List<Classified> {
        val rows = candidates.map { candidate ->
            ContactCsv.Row(
                rowNumber = candidate.index + 1,
                name = candidate.name,
                phones = candidate.numbers,
                emails = candidate.emails
            )
        }
        val annotated = ContactCsv.annotate(
            rows,
            existing.map { ref ->
                ContactCsv.Existing(
                    ref.key,
                    ContactCsv.Row(
                        name = ref.name, phones = ref.numbers,
                        emails = ref.emails
                    )
                )
            }
        )
        return annotated.map { item ->
            val dup = item.duplicate
            when {
                dup == null -> Classified(
                    item.row.rowNumber - 1, DuplicateClass.NEW
                )
                dup.existingKey != null -> Classified(
                    index = item.row.rowNumber - 1,
                    classification = DuplicateClass.DUPLICATE_EXISTING,
                    existingKey = dup.existingKey,
                    existingName = dup.existingName,
                    reasons = dup.reasons
                )
                else -> Classified(
                    index = item.row.rowNumber - 1,
                    classification = DuplicateClass.DUPLICATE_IN_FILE,
                    earlierIndex = dup.earlierRowNumber - 1,
                    reasons = dup.reasons
                )
            }
        }
    }

    /** What to do with a duplicate; chosen by the user, never assumed. */
    enum class DuplicatePolicy { SKIP, MERGE, KEEP_BOTH }

    // ---- Outcome ---------------------------------------------------------

    enum class Outcome { SUCCESS, PARTIAL, CANCELLED, FAILURE }

    /**
     * Honest result word. Duplicates skipped by the chosen policy are
     * a success (reported in the counts), not a failure; anything
     * failed or any association that could not be mapped makes it
     * partial unless nothing at all landed, which is a failure.
     */
    fun outcome(
        selected: Int,
        added: Int,
        merged: Int,
        failed: Int,
        associationsUnmapped: Int,
        cancelled: Boolean = false
    ): Outcome = when {
        cancelled -> Outcome.CANCELLED
        selected <= 0 -> Outcome.FAILURE
        failed > 0 && added + merged == 0 -> Outcome.FAILURE
        failed > 0 || associationsUnmapped > 0 -> Outcome.PARTIAL
        else -> Outcome.SUCCESS
    }
}
