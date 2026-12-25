package com.lephono.bisto.core

import java.security.MessageDigest

/**
 * Batch D item 6: pure decisions for Google Drive backup/restore.
 *
 * The Drive REST client itself lives in data/DriveBackup.kt
 * (HttpURLConnection, no extra dependencies). Everything that can be
 * decided without Android or the network — which Drive files count as
 * importable Lephono backups, file naming, integrity hashing, and
 * restore-conflict judgement — lives here so it is unit-tested.
 *
 * Scope honesty: Lephono asks Google only for the `drive.file` scope,
 * so it can see and touch only files it created itself. A backup the
 * owner copied into Drive through the file picker is NOT visible to
 * this list; restoring that one still goes through the picker (SAF),
 * which is not Drive sign-in and is never labelled as such.
 */
object DriveBackupCore {

    /** OAuth scope requested: per-file access to Lephono-created files. */
    const val SCOPE = "https://www.googleapis.com/auth/drive.file"

    /** appProperties marker stamped on every backup Lephono uploads. */
    const val PROP_MARKER_KEY = "lephonoBackup"
    const val PROP_MARKER_VALUE = "1"
    const val PROP_SHA256 = "sha256"
    const val PROP_EXPORTED_AT = "exportedAt"
    const val PROP_FORMAT_VERSION = "formatVersion"

    private val NAME_PATTERN = Regex("""lephono-backup-\d{8}-\d{4}.*\.json""")

    /** Drive file name for a backup exported at [exportedAtMs] (local stamp). */
    fun fileName(stamp: String): String = "lephono-backup-$stamp.json"

    /**
     * A Drive file is offered for restore only when it is recognizably a
     * Lephono backup: our appProperties marker, our name shape, JSON, and
     * non-empty. Anything else in the account is never listed — with the
     * drive.file scope it would not even be visible, and this filter is
     * the second lock. Content is still fully validated (format,
     * version, SHA-256) after download, before anything is applied.
     */
    fun isImportable(
        name: String,
        mimeType: String,
        sizeBytes: Long,
        appProperties: Map<String, String>,
        trashed: Boolean
    ): Boolean {
        if (trashed || sizeBytes <= 0) return false
        if (appProperties[PROP_MARKER_KEY] != PROP_MARKER_VALUE) return false
        if (!NAME_PATTERN.matches(name.trim())) return false
        return mimeType.isBlank() ||
            mimeType == "application/json" ||
            mimeType == "text/plain" ||
            mimeType == "application/octet-stream"
    }

    /** SHA-256 hex of the exact backup bytes; stored in appProperties. */
    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /** Integrity verdict for a downloaded backup vs its stored hash. */
    enum class Integrity { OK, MISMATCH, NO_STORED_HASH }

    fun integrity(bytes: ByteArray, storedSha256: String?): Integrity = when {
        storedSha256.isNullOrBlank() -> Integrity.NO_STORED_HASH
        sha256Hex(bytes).equals(storedSha256.trim(), ignoreCase = true) -> Integrity.OK
        else -> Integrity.MISMATCH
    }

    /**
     * Upload conflict: an identical backup (same SHA-256) already in
     * Drive means uploading again would only duplicate it. Same name
     * with different content is NOT a conflict — Drive keeps both, and
     * the list shows both with their dates.
     */
    fun alreadyUploaded(sha256: String, existingSha256: Collection<String>): Boolean =
        existingSha256.any { it.equals(sha256, ignoreCase = true) }

    /** Restore conflict judgement shown before the owner applies. */
    enum class RestoreConflict {
        /** Backup is at least as new as the last local backup/restore. */
        NONE,
        /** Backup predates the last successful local backup: warn, allow. */
        OLDER_THAN_LAST_BACKUP,
        /** No exported-at stamp to judge by: warn, allow. */
        UNKNOWN_AGE
    }

    fun restoreConflict(exportedAtMs: Long, lastLocalSuccessMs: Long): RestoreConflict =
        when {
            exportedAtMs <= 0L -> RestoreConflict.UNKNOWN_AGE
            lastLocalSuccessMs > 0L && exportedAtMs < lastLocalSuccessMs ->
                RestoreConflict.OLDER_THAN_LAST_BACKUP
            else -> RestoreConflict.NONE
        }
}
