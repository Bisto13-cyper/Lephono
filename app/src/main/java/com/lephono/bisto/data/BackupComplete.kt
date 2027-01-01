package com.lephono.bisto.data

import android.content.ContentValues
import android.content.Context
import com.lephono.bisto.core.BackupCrypto
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Base64

/**
 * 1.9.28 item 5: backup EVERYTHING, plus the extensible registry that
 * keeps it true as new stores land.
 *
 * The structured sections in [Backup] already carry every store that
 * existed up to 1.9.27 (settings, contacts, messages, tags, notes,
 * SIMs, trees/graph, themes, screening, call history, ...). This file
 * closes the remaining gaps and, more importantly, makes completeness
 * the default for future stores:
 *
 *  1. **Files** — every file under `filesDir`, the external files dir
 *     and the no-backup files dir is carried as a base64 entry with its
 *     size and SHA-256: group/message-group pictures (`groups/`),
 *     contact photo overrides (`contact_photos/`), call-screen
 *     backgrounds incl. per-contact ones (`callbg/`), call recordings
 *     (`recordings/`), diagnostics. The only exclusion is `backups/`
 *     (local backup copies — nesting a backup inside itself) and files
 *     over the size caps, which are named in [BackupCompleteData.skipped]
 *     instead of being dropped silently.
 *  2. **Raw SharedPreferences** — every prefs file, typed value by
 *     typed value. This catches keys the structured codec does not
 *     model (conversation address->thread map, message-group
 *     seeded/next-id, per-contact call backgrounds, hidden-unlocked,
 *     ...) and automatically covers any future prefs-backed store.
 *     Excluded: the app-lock PIN file (secret, see below), transient
 *     pending-call/outgoing-message state, and individual transient
 *     keys (backup folder URI, last backup result, last post-call card).
 *  3. **Raw database tables** — any `lephono.db` table that is not one
 *     of the structured tables (style/grp/grp_member/blocked) and not
 *     the codes vault is dumped row by row, so a future table is backed
 *     up before anyone writes a structured codec for it. Restore is
 *     insert-or-replace into the existing table; a table this build
 *     does not have is counted skipped, never created from file SQL.
 *  4. **Providers** — a store that fits none of the above registers a
 *     [BackupStoreProvider] in [BackupSectionRegistry.providers].
 *
 * Every item is assigned to one of the eight [Backup.SectionKind]s so
 * section export/import covers it too; unregistered prefs files, file
 * directories and tables default to APP_SETTINGS (still backed up,
 * just filed under App settings until someone registers them properly).
 *
 * **Secrets** (codes vault contents, app-lock PIN salt+hash) are NOT
 * part of [BackupCompleteData]. They live in [BackupSecretsData] and
 * are only collected when the caller encrypts the backup with a
 * password (item 37) or the owner explicitly chose a warned plaintext
 * export. Restore likewise applies them only when the caller passes
 * `allowSecrets = true` after decrypting or after that same warning.
 *
 * ### Adding a new store (coordinator checklist)
 *  - Prefs-backed: nothing required for completeness. Add one line to
 *    [BackupSectionRegistry.PREFS_SECTION] to file it under the right
 *    section card instead of App settings.
 *  - File-backed under filesDir: same, one line in
 *    [BackupSectionRegistry.FILE_DIR_SECTION].
 *  - New Db table: nothing required; add to
 *    [BackupSectionRegistry.DB_TABLE_SECTION] for section filing. If
 *    the table holds secrets, add it to `SECRET_DB_TABLES` and carry
 *    it through [BackupSecretsData] instead.
 *  - Anything else: implement [BackupStoreProvider] and add it to
 *    [BackupSectionRegistry.providers].
 *  - Then add a round-trip assertion in BackupCompleteTest.
 */
interface BackupStoreProvider {
    /** Stable id written into the backup; never rename after shipping. */
    val id: String

    /** Section card this store belongs to. */
    val kind: Backup.SectionKind

    /** This store as JSON, or null when it currently holds nothing. */
    fun export(context: Context): JSONObject?

    /** Merge [data] back in; returns how many items were applied. */
    fun import(context: Context, data: JSONObject): Int
}

object BackupSectionRegistry {

    /** Prefs file name -> section. Unlisted files default to APP_SETTINGS. */
    val PREFS_SECTION: Map<String, Backup.SectionKind> = mapOf(
        "lephono" to Backup.SectionKind.APP_SETTINGS,
        "lephono_call_screen" to Backup.SectionKind.APP_SETTINGS,
        "lephono_screening" to Backup.SectionKind.APP_SETTINGS,
        "lephono_sim_identities" to Backup.SectionKind.APP_SETTINGS,
        "lephono_backup_rotation" to Backup.SectionKind.APP_SETTINGS,
        "lephono_saved_themes" to Backup.SectionKind.THEMES,
        "lephono_contact_meta" to Backup.SectionKind.CONTACTS,
        "lephono_contact_tags" to Backup.SectionKind.CONTACTS,
        "lephono_group_prefs" to Backup.SectionKind.CONTACTS,
        "lephono_photo_overrides" to Backup.SectionKind.CONTACTS,
        "lephono_message_meta" to Backup.SectionKind.MESSAGES,
        "lephono_conversation_meta" to Backup.SectionKind.MESSAGES,
        "lephono_message_groups" to Backup.SectionKind.MESSAGES,
        "lephono_message_drafts" to Backup.SectionKind.MESSAGES,
        "lephono_notes" to Backup.SectionKind.NOTES,
        "lephono_call_notes" to Backup.SectionKind.NOTES,
        "lephono_call_extras" to Backup.SectionKind.NOTES,
        "lephono_tree_builder" to Backup.SectionKind.TREE,
        "lephono_family_tree" to Backup.SectionKind.TREE,
        "lephono_recent_activity" to Backup.SectionKind.RECENTS,
        "lephono_activity_log" to Backup.SectionKind.RECENTS,
        "lephono_ussd_history" to Backup.SectionKind.RECENTS,
        // 1.9.28 stores (raw capture files them by section; the
        // structured appData keys carry the same stores too).
        "lephono_ringtone_prefs" to Backup.SectionKind.APP_SETTINGS,
        "lephono_vibration_prefs" to Backup.SectionKind.APP_SETTINGS,
        "lephono_call_forwarding" to Backup.SectionKind.APP_SETTINGS,
        "lephono_call_duration_guard" to Backup.SectionKind.APP_SETTINGS,
        "lephono_auto_theme" to Backup.SectionKind.THEMES,
        "lephono_custom_fonts" to Backup.SectionKind.THEMES,
        "lephono_app_icon" to Backup.SectionKind.THEMES,
        "lephono_scheduled_sms" to Backup.SectionKind.MESSAGES,
        "lephono_activity_report" to Backup.SectionKind.RECENTS,
        "lephono_note_folders" to Backup.SectionKind.NOTES,
        "lephono_note_templates" to Backup.SectionKind.NOTES
    )

    /** First path segment under filesDir -> section. */
    val FILE_DIR_SECTION: Map<String, Backup.SectionKind> = mapOf(
        "groups" to Backup.SectionKind.CONTACTS,
        "contact_photos" to Backup.SectionKind.CONTACTS,
        "callbg" to Backup.SectionKind.APP_SETTINGS,
        "recordings" to Backup.SectionKind.RECENTS,
        "diagnostics" to Backup.SectionKind.APP_SETTINGS,
        // 1.9.28 custom font files (also structured in Themes).
        "fonts" to Backup.SectionKind.THEMES
    )

    /** Db table -> section for tables carried raw (see class doc). */
    val DB_TABLE_SECTION: Map<String, Backup.SectionKind> = mapOf(
        "prefs" to Backup.SectionKind.APP_SETTINGS
    )

    /** Structured tables: carried by [Backup]'s own sections, not raw. */
    val STRUCTURED_DB_TABLES = setOf("style", "grp", "grp_member", "blocked")

    /** Secret tables: only ever in an encrypted / warned backup. */
    val SECRET_DB_TABLES = setOf("codes")

    /** Prefs files never carried raw: secret or purely transient. */
    val EXCLUDED_PREFS_FILES = setOf(
        // App-lock PIN salt+hash: secret, BackupSecretsData only.
        "lephono_app_lock",
        // In-flight call note/recording stash; consumed at call end.
        "lephono_pending_call_artifacts",
        // Pending outgoing-message status; restoring it could resend.
        "lephono_outgoing_messages",
        // 1.9.28 self-check reveal flag: a hidden-UI state, never
        // backed up or restored onto another device.
        "lephono_selfcheck"
    )

    /** Individual transient keys inside otherwise-backed-up prefs files. */
    val EXCLUDED_PREFS_KEYS: Map<String, Set<String>> = mapOf(
        "lephono" to setOf(
            // SAF folder grant does not travel; owner picks again.
            Prefs.KEY_BACKUP_FOLDER,
            Prefs.KEY_BACKUP_LAST_OK,
            Prefs.KEY_BACKUP_LAST_ERROR,
            // Last post-call card; transient by design.
            "post_call_last"
        )
    )

    /** Directories under filesDir never nested into a backup. */
    val EXCLUDED_FILE_DIRS = setOf("backups")

    /**
     * Structured providers for stores that are neither prefs, files nor
     * Db tables. Coordinator: append new stores here (see class doc).
     */
    val providers: List<BackupStoreProvider> = emptyList()

    fun kindForPrefsFile(name: String): Backup.SectionKind =
        PREFS_SECTION[name] ?: Backup.SectionKind.APP_SETTINGS

    fun kindForFilePath(relPath: String): Backup.SectionKind {
        // relPath is "<root>/<dir>/..."; root is files/external/nobackup.
        val dir = relPath.split('/').getOrNull(1) ?: ""
        return FILE_DIR_SECTION[dir] ?: Backup.SectionKind.APP_SETTINGS
    }

    fun kindForDbTable(name: String): Backup.SectionKind =
        DB_TABLE_SECTION[name] ?: Backup.SectionKind.APP_SETTINGS

    fun kindById(id: String): Backup.SectionKind =
        Backup.SectionKind.entries.firstOrNull { it.id == id }
            ?: Backup.SectionKind.APP_SETTINGS
}

/** One app-private file, base64 with size + hash honesty. */
data class BackupFileEntry(
    /** "<root>/<relative path>", root = files | external | nobackup. */
    val path: String,
    val kindId: String,
    val sizeBytes: Long,
    val sha256: String,
    val modifiedAt: Long,
    val base64: String
)

/** One typed SharedPreferences value. [value] is its string form. */
data class BackupRawPref(
    val file: String,
    val kindId: String,
    val key: String,
    /** string | int | long | float | boolean | stringSet (JSON array). */
    val type: String,
    val value: String
)

/** One row of a raw (non-structured, non-secret) Db table. */
data class BackupRawDbRow(
    val table: String,
    val kindId: String,
    /** Column -> (type, string form); type as in [BackupRawPref] + blob. */
    val values: Map<String, Pair<String, String>>
)

/** Everything item 5 adds on top of the structured sections. */
data class BackupCompleteData(
    val files: List<BackupFileEntry> = emptyList(),
    val rawPrefs: List<BackupRawPref> = emptyList(),
    val rawDbRows: List<BackupRawDbRow> = emptyList(),
    /** Provider id -> its JSON text. */
    val providers: Map<String, String> = emptyMap(),
    /** Provider id -> section kind id. */
    val providerKinds: Map<String, String> = emptyMap(),
    /** Named exclusions (too large, unreadable, local backup copies). */
    val skipped: List<String> = emptyList()
) {
    val isEmpty: Boolean
        get() = files.isEmpty() && rawPrefs.isEmpty() &&
            rawDbRows.isEmpty() && providers.isEmpty()

    val totalFileBytes: Long get() = files.sumOf { it.sizeBytes }

    /** Rough item count for section previews. */
    val count: Int
        get() = files.size + rawPrefs.size + rawDbRows.size + providers.size

    fun countFor(kind: Backup.SectionKind): Int =
        files.count { it.kindId == kind.id } +
            rawPrefs.count { it.kindId == kind.id } +
            rawDbRows.count { it.kindId == kind.id } +
            providers.keys.count { providerKinds[it] == kind.id }

    /** Only [kind]'s slice (section export/import). */
    fun slice(kind: Backup.SectionKind): BackupCompleteData =
        BackupCompleteData(
            files = files.filter { it.kindId == kind.id },
            rawPrefs = rawPrefs.filter { it.kindId == kind.id },
            rawDbRows = rawDbRows.filter { it.kindId == kind.id },
            providers = providers.filterKeys { providerKinds[it] == kind.id },
            providerKinds = providerKinds.filterValues { it == kind.id },
            skipped = skipped
        )

    companion object {
        fun merge(parts: List<BackupCompleteData>): BackupCompleteData? {
            if (parts.isEmpty()) return null
            return BackupCompleteData(
                files = parts.flatMap { it.files }.distinctBy { it.path },
                rawPrefs = parts.flatMap { it.rawPrefs }
                    .distinctBy { it.file + "\u0000" + it.key },
                rawDbRows = parts.flatMap { it.rawDbRows }.distinct(),
                providers = parts.fold(emptyMap()) { acc, p -> acc + p.providers },
                providerKinds = parts.fold(emptyMap()) { acc, p ->
                    acc + p.providerKinds
                },
                skipped = parts.flatMap { it.skipped }.distinct()
            )
        }
    }
}

/**
 * The secrets section: codes vault contents (decrypted on the exporting
 * device, re-encrypted under the restoring device's Keystore key) and
 * the app-lock PIN salt+hash (restoring it restores the same PIN).
 * Only ever written into a password-encrypted backup, or a plaintext
 * backup the owner explicitly chose after a warning. Never scheduled.
 */
data class BackupSecretsData(
    val codes: List<Code> = emptyList(),
    val pinSaltBase64: String = "",
    val pinHashBase64: String = ""
) {
    data class Code(
        val label: String,
        val kind: Int,
        val payload: String,
        val note: String = "",
        val created: Long = 0L,
        val lastUsed: Long = 0L,
        val uses: Int = 0
    )

    val isEmpty: Boolean
        get() = codes.isEmpty() && pinHashBase64.isBlank()

    val count: Int get() = codes.size + if (pinHashBase64.isBlank()) 0 else 1
}

object BackupCompleteStore {

    /** A single file larger than this is named in skipped, not carried. */
    const val MAX_FILE_BYTES = 25L * 1024 * 1024

    /** Total carried file bytes; beyond this, later files are skipped. */
    const val MAX_TOTAL_FILE_BYTES = 128L * 1024 * 1024

    data class Estimate(
        val fileCount: Int,
        val fileBytes: Long,
        val skippedCount: Int
    )

    data class AppliedCounts(
        val filesRestored: Int = 0,
        val filesSkipped: Int = 0,
        val rawPrefsApplied: Int = 0,
        val rawDbRowsApplied: Int = 0,
        val rawDbRowsSkipped: Int = 0,
        val providersApplied: Int = 0
    ) {
        val total: Int
            get() = filesRestored + rawPrefsApplied + rawDbRowsApplied +
                providersApplied
    }

    // ---- Collect ------------------------------------------------------------

    private fun roots(context: Context): List<Pair<String, File?>> {
        val app = context.applicationContext
        return listOf(
            "files" to app.filesDir,
            "external" to try {
                app.getExternalFilesDir(null)
            } catch (t: Throwable) {
                null
            },
            "nobackup" to app.noBackupFilesDir
        )
    }

    private fun walkFiles(
        context: Context
    ): List<Triple<String, File, Long>> {
        val out = ArrayList<Triple<String, File, Long>>()
        for ((rootName, root) in roots(context)) {
            if (root == null || !root.isDirectory) continue
            root.walkTopDown().forEach { file ->
                if (!file.isFile) return@forEach
                val rel = file.relativeTo(root).path
                    .replace(File.separatorChar, '/')
                if (rootName == "files" &&
                    rel.substringBefore('/') in
                    BackupSectionRegistry.EXCLUDED_FILE_DIRS
                ) {
                    return@forEach
                }
                out.add(Triple("$rootName/$rel", file, file.length()))
            }
        }
        return out.sortedBy { it.first }
    }

    /** Size honesty for the export UI, without reading file contents. */
    fun estimate(context: Context): Estimate {
        var count = 0
        var bytes = 0L
        var skipped = 0
        for ((_, _, size) in walkFiles(context)) {
            if (size > MAX_FILE_BYTES ||
                bytes + size > MAX_TOTAL_FILE_BYTES
            ) {
                skipped++
            } else {
                count++
                bytes += size
            }
        }
        return Estimate(count, bytes, skipped)
    }

    /**
     * Collect the complete payload. [kinds] null = every section (full
     * backup); otherwise only those sections' items. Call off the main
     * thread: recordings/images are read and base64-encoded here.
     */
    fun collect(
        context: Context,
        kinds: Set<Backup.SectionKind>? = null,
        includeFiles: Boolean = true
    ): BackupCompleteData {
        val app = context.applicationContext
        val skipped = ArrayList<String>()
        val files = ArrayList<BackupFileEntry>()
        if (includeFiles) {
            var total = 0L
            for ((path, file, size) in walkFiles(app)) {
                val kind = BackupSectionRegistry.kindForFilePath(path)
                if (kinds != null && kind !in kinds) continue
                when {
                    size > MAX_FILE_BYTES -> skipped.add(
                        "$path (${size} bytes, over the " +
                            "$MAX_FILE_BYTES-byte per-file limit)"
                    )
                    total + size > MAX_TOTAL_FILE_BYTES -> skipped.add(
                        "$path (${size} bytes, over the " +
                            "$MAX_TOTAL_FILE_BYTES-byte total limit)"
                    )
                    else -> try {
                        val bytes = file.readBytes()
                        total += bytes.size
                        files.add(
                            BackupFileEntry(
                                path = path,
                                kindId = kind.id,
                                sizeBytes = bytes.size.toLong(),
                                sha256 = BackupCrypto.sha256Hex(bytes),
                                modifiedAt = file.lastModified(),
                                base64 = Base64.getEncoder()
                                    .encodeToString(bytes)
                            )
                        )
                    } catch (t: Throwable) {
                        skipped.add("$path (could not be read)")
                    }
                }
            }
            if (File(app.filesDir, "backups").isDirectory) {
                skipped.add(
                    "backups/ (local backup copies are not nested " +
                        "inside a backup)"
                )
            }
        }
        val (providerData, providerKinds) = collectProviders(app, kinds)
        return BackupCompleteData(
            files = files,
            rawPrefs = collectRawPrefs(app, kinds),
            rawDbRows = collectRawDbRows(app, kinds),
            providers = providerData,
            providerKinds = providerKinds,
            skipped = skipped
        )
    }

    private fun collectProviders(
        context: Context,
        kinds: Set<Backup.SectionKind>?
    ): Pair<Map<String, String>, Map<String, String>> {
        val data = LinkedHashMap<String, String>()
        val kindIds = LinkedHashMap<String, String>()
        for (provider in BackupSectionRegistry.providers) {
            if (kinds != null && provider.kind !in kinds) continue
            try {
                provider.export(context)?.let {
                    data[provider.id] = it.toString()
                    kindIds[provider.id] = provider.kind.id
                }
            } catch (t: Throwable) {
                // One broken provider must not empty the whole backup.
            }
        }
        return data to kindIds
    }

    private fun collectRawPrefs(
        context: Context,
        kinds: Set<Backup.SectionKind>?
    ): List<BackupRawPref> {
        val out = ArrayList<BackupRawPref>()
        val dir = File(context.applicationInfo.dataDir, "shared_prefs")
        val names = dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".xml") }
            ?.map { it.name.removeSuffix(".xml") }
            ?.sorted()
            ?: return out
        for (name in names) {
            if (name in BackupSectionRegistry.EXCLUDED_PREFS_FILES) continue
            val kind = BackupSectionRegistry.kindForPrefsFile(name)
            if (kinds != null && kind !in kinds) continue
            val excludedKeys =
                BackupSectionRegistry.EXCLUDED_PREFS_KEYS[name].orEmpty()
            val all = try {
                context.getSharedPreferences(name, Context.MODE_PRIVATE).all
            } catch (t: Throwable) {
                continue
            }
            for ((key, value) in all.toSortedMap()) {
                if (key in excludedKeys || value == null) continue
                val (type, text) = when (value) {
                    is String -> "string" to value
                    is Int -> "int" to value.toString()
                    is Long -> "long" to value.toString()
                    is Float -> "float" to value.toString()
                    is Boolean -> "boolean" to value.toString()
                    is Set<*> -> "stringSet" to JSONArray(
                        value.map { it.toString() }.sorted()
                    ).toString()
                    else -> continue
                }
                out.add(BackupRawPref(name, kind.id, key, type, text))
            }
        }
        return out
    }

    private fun collectRawDbRows(
        context: Context,
        kinds: Set<Backup.SectionKind>?
    ): List<BackupRawDbRow> {
        val out = ArrayList<BackupRawDbRow>()
        try {
            val db = Db(context).readableDatabase
            val tables = ArrayList<String>()
            db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table'", null
            ).use { c ->
                while (c.moveToNext()) tables.add(c.getString(0))
            }
            for (table in tables.sorted()) {
                if (table in BackupSectionRegistry.STRUCTURED_DB_TABLES ||
                    table in BackupSectionRegistry.SECRET_DB_TABLES ||
                    table == "android_metadata" ||
                    table == "sqlite_sequence"
                ) {
                    continue
                }
                val kind = BackupSectionRegistry.kindForDbTable(table)
                if (kinds != null && kind !in kinds) continue
                // Table names come from sqlite_master, never from input.
                db.rawQuery("SELECT * FROM \"$table\"", null).use { c ->
                    while (c.moveToNext()) {
                        val values = LinkedHashMap<String, Pair<String, String>>()
                        for (i in 0 until c.columnCount) {
                            val column = c.getColumnName(i)
                            values[column] = when (c.getType(i)) {
                                android.database.Cursor.FIELD_TYPE_INTEGER ->
                                    "long" to c.getLong(i).toString()
                                android.database.Cursor.FIELD_TYPE_FLOAT ->
                                    "float" to c.getDouble(i).toString()
                                android.database.Cursor.FIELD_TYPE_BLOB ->
                                    "blob" to Base64.getEncoder()
                                        .encodeToString(c.getBlob(i))
                                android.database.Cursor.FIELD_TYPE_NULL ->
                                    "null" to ""
                                else -> "string" to (c.getString(i) ?: "")
                            }
                        }
                        out.add(BackupRawDbRow(table, kind.id, values))
                    }
                }
            }
        } catch (t: Throwable) {
            // A locked/corrupt Db must not empty the rest of the backup.
        }
        return out
    }

    // ---- Apply --------------------------------------------------------------

    /**
     * Apply [data] for [kinds] (null = all). Runs BEFORE the structured
     * restore in [Backup.applySelective]: raw values land first, then
     * structured merges win where both model the same store, while
     * keys/files only the raw layer knows survive untouched.
     */
    fun apply(
        context: Context,
        data: BackupCompleteData,
        kinds: Set<Backup.SectionKind>? = null
    ): AppliedCounts {
        val app = context.applicationContext
        var filesRestored = 0
        var filesSkipped = 0
        for (entry in data.files) {
            if (kinds != null &&
                BackupSectionRegistry.kindById(entry.kindId) !in kinds
            ) {
                continue
            }
            if (restoreFile(app, entry)) filesRestored++ else filesSkipped++
        }
        var rawPrefsApplied = 0
        val byFile = data.rawPrefs
            .filter {
                kinds == null ||
                    BackupSectionRegistry.kindById(it.kindId) in kinds
            }
            .filter { it.file !in BackupSectionRegistry.EXCLUDED_PREFS_FILES }
            .groupBy { it.file }
        for ((file, entries) in byFile) {
            try {
                val editor = app.getSharedPreferences(
                    file, Context.MODE_PRIVATE
                ).edit()
                val excludedKeys =
                    BackupSectionRegistry.EXCLUDED_PREFS_KEYS[file].orEmpty()
                for (entry in entries) {
                    if (entry.key in excludedKeys) continue
                    when (entry.type) {
                        "string" -> editor.putString(entry.key, entry.value)
                        "int" -> entry.value.toIntOrNull()
                            ?.let { editor.putInt(entry.key, it) }
                        "long" -> entry.value.toLongOrNull()
                            ?.let { editor.putLong(entry.key, it) }
                        "float" -> entry.value.toFloatOrNull()
                            ?.let { editor.putFloat(entry.key, it) }
                        "boolean" -> editor.putBoolean(
                            entry.key, entry.value == "true"
                        )
                        "stringSet" -> {
                            val arr = JSONArray(entry.value)
                            val set = HashSet<String>()
                            for (i in 0 until arr.length()) {
                                set.add(arr.optString(i))
                            }
                            editor.putStringSet(entry.key, set)
                        }
                        else -> continue
                    }
                    rawPrefsApplied++
                }
                editor.apply()
            } catch (t: Throwable) {
            }
        }
        var dbApplied = 0
        var dbSkipped = 0
        try {
            val db = Db(app).writableDatabase
            val existingTables = HashSet<String>()
            db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table'", null
            ).use { c ->
                while (c.moveToNext()) existingTables.add(c.getString(0))
            }
            for (row in data.rawDbRows) {
                if (kinds != null &&
                    BackupSectionRegistry.kindById(row.kindId) !in kinds
                ) {
                    continue
                }
                if (row.table !in existingTables ||
                    row.table in BackupSectionRegistry.SECRET_DB_TABLES ||
                    row.table in BackupSectionRegistry.STRUCTURED_DB_TABLES
                ) {
                    dbSkipped++
                    continue
                }
                val values = ContentValues()
                for ((column, typed) in row.values) {
                    val (type, text) = typed
                    when (type) {
                        "long" -> text.toLongOrNull()
                            ?.let { values.put(column, it) }
                        "float" -> text.toDoubleOrNull()
                            ?.let { values.put(column, it) }
                        "blob" -> try {
                            values.put(
                                column, Base64.getDecoder().decode(text)
                            )
                        } catch (t: Throwable) {
                        }
                        "null" -> values.putNull(column)
                        else -> values.put(column, text)
                    }
                }
                val id = db.insertWithOnConflict(
                    row.table, null, values,
                    android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE
                )
                if (id >= 0) dbApplied++ else dbSkipped++
            }
        } catch (t: Throwable) {
        }
        // Absolute app-private paths inside raw prefs (call-screen
        // backgrounds, message-group pictures, recording index) point
        // at the exporting install's filesDir; remap them onto this
        // install's, where the files just landed. Same-package
        // restores are unaffected (paths already match).
        remapAppFilePaths(app)
        var providersApplied = 0
        for (provider in BackupSectionRegistry.providers) {
            if (kinds != null && provider.kind !in kinds) continue
            val text = data.providers[provider.id] ?: continue
            try {
                providersApplied += provider.import(app, JSONObject(text))
            } catch (t: Throwable) {
            }
        }
        return AppliedCounts(
            filesRestored, filesSkipped, rawPrefsApplied,
            dbApplied, dbSkipped, providersApplied
        )
    }

    /** Rewrite stored absolute filesDir paths onto this install. */
    private fun remapAppFilePaths(context: Context) {
        fun remap(path: String): String {
            val marker = "/files/"
            val at = path.indexOf(marker)
            if (at < 0) return path
            val rel = path.substring(at + marker.length)
            val dest = File(context.filesDir, rel)
            return if (dest.isFile) dest.absolutePath else path
        }
        try {
            val callScreen = context.getSharedPreferences(
                "lephono_call_screen", Context.MODE_PRIVATE
            )
            val editor = callScreen.edit()
            var changed = false
            for ((key, value) in callScreen.all) {
                if (value is String &&
                    (key == "general_bg_path" ||
                        key.startsWith("contact_bg:"))
                ) {
                    val mapped = remap(value)
                    if (mapped != value) {
                        editor.putString(key, mapped)
                        changed = true
                    }
                }
            }
            if (changed) editor.apply()
        } catch (t: Throwable) {
        }
        try {
            val groups = MessageGroups.all(context)
            for (group in groups) {
                if (group.backgroundImage.isBlank()) continue
                val mapped = "file://" + remap(
                    group.backgroundImage.removePrefix("file://")
                )
                if (mapped != group.backgroundImage) {
                    MessageGroups.saveGroup(
                        context, group.copy(backgroundImage = mapped)
                    )
                }
            }
        } catch (t: Throwable) {
        }
        try {
            for (recording in CallExtras.allRecordings(context)) {
                val mapped = remap(recording.path)
                if (mapped != recording.path) {
                    // Also re-stamps the session's marks with the
                    // new path (CallExtras.setRecordingForCall).
                    CallExtras.setRecordingForCall(
                        context, recording.number,
                        recording.callStart, mapped
                    )
                }
            }
        } catch (t: Throwable) {
        }
    }

    private fun restoreFile(context: Context, entry: BackupFileEntry): Boolean {
        return try {
            val rootName = entry.path.substringBefore('/')
            val rel = entry.path.substringAfter('/', "")
            if (rel.isBlank() || rel.contains("..") ||
                rel.startsWith("/") || rel.contains('\\')
            ) {
                return false
            }
            if (rootName == "files" &&
                rel.substringBefore('/') in
                BackupSectionRegistry.EXCLUDED_FILE_DIRS
            ) {
                return false
            }
            val root = roots(context).firstOrNull { it.first == rootName }
                ?.second ?: return false
            val dest = File(root, rel)
            // Canonical containment: a crafted path must stay in the root.
            if (!dest.canonicalPath.startsWith(
                    root.canonicalPath + File.separator
                )
            ) {
                return false
            }
            val bytes = Base64.getDecoder().decode(entry.base64)
            if (bytes.size.toLong() != entry.sizeBytes) return false
            if (entry.sha256.isNotBlank() &&
                BackupCrypto.sha256Hex(bytes) != entry.sha256
            ) {
                return false
            }
            dest.parentFile?.mkdirs()
            dest.writeBytes(bytes)
            if (entry.modifiedAt > 0) dest.setLastModified(entry.modifiedAt)
            true
        } catch (t: Throwable) {
            false
        }
    }

    // ---- Secrets --------------------------------------------------------------

    /** Collect vault + PIN. Call ONLY for encrypted/warned exports. */
    fun collectSecrets(context: Context): BackupSecretsData {
        val app = context.applicationContext
        val codes = try {
            CodesRepo(Db(app)).all().map {
                BackupSecretsData.Code(
                    label = it.label, kind = it.kind, payload = it.payload,
                    note = it.note, created = it.created,
                    lastUsed = it.lastUsed, uses = it.uses
                )
            }
        } catch (t: Throwable) {
            emptyList()
        }
        val pinPrefs = app.getSharedPreferences(
            "lephono_app_lock", Context.MODE_PRIVATE
        )
        return BackupSecretsData(
            codes = codes,
            pinSaltBase64 = pinPrefs.getString("pin_salt", "") ?: "",
            pinHashBase64 = pinPrefs.getString("pin_hash", "") ?: ""
        )
    }

    /**
     * Apply secrets. The caller must already have decrypted the backup
     * or shown the plaintext warning; [Backup.applySelective] gates this
     * behind its `allowSecrets` parameter. Codes already present (same
     * label+kind+payload) are not duplicated. Returns items applied.
     */
    fun applySecrets(context: Context, secrets: BackupSecretsData): Int {
        val app = context.applicationContext
        var applied = 0
        try {
            val db = Db(app)
            val repo = CodesRepo(db)
            val existing = repo.all()
                .map { Triple(it.label, it.kind, it.payload) }.toSet()
            for (code in secrets.codes) {
                if (Triple(code.label, code.kind, code.payload) in existing) {
                    continue
                }
                val id = repo.add(code.label, code.kind, code.payload, code.note)
                if (id > 0) {
                    // Preserve the original timestamps/usage count.
                    val values = ContentValues().apply {
                        if (code.created > 0) put("created", code.created)
                        put("last_used", code.lastUsed)
                        put("uses", code.uses)
                    }
                    db.writableDatabase.update(
                        "codes", values, "id = ?", arrayOf(id.toString())
                    )
                    applied++
                }
            }
        } catch (t: Throwable) {
        }
        if (secrets.pinHashBase64.isNotBlank() &&
            secrets.pinSaltBase64.isNotBlank()
        ) {
            try {
                app.getSharedPreferences(
                    "lephono_app_lock", Context.MODE_PRIVATE
                ).edit()
                    .putString("pin_salt", secrets.pinSaltBase64)
                    .putString("pin_hash", secrets.pinHashBase64)
                    .apply()
                AppLock.lockAll()
                applied++
            } catch (t: Throwable) {
            }
        }
        return applied
    }

    // ---- Codec ----------------------------------------------------------------

    fun completeToJson(data: BackupCompleteData): JSONObject {
        val o = JSONObject()
        o.put("files", JSONArray(data.files.map { f ->
            JSONObject()
                .put("path", f.path).put("kind", f.kindId)
                .put("size", f.sizeBytes).put("sha256", f.sha256)
                .put("modifiedAt", f.modifiedAt).put("base64", f.base64)
        }))
        o.put("rawPrefs", JSONArray(data.rawPrefs.map { p ->
            JSONObject()
                .put("file", p.file).put("kind", p.kindId)
                .put("key", p.key).put("type", p.type).put("value", p.value)
        }))
        o.put("rawDbRows", JSONArray(data.rawDbRows.map { row ->
            val values = JSONObject()
            for ((column, typed) in row.values) {
                values.put(
                    column,
                    JSONObject().put("t", typed.first).put("v", typed.second)
                )
            }
            JSONObject().put("table", row.table).put("kind", row.kindId)
                .put("values", values)
        }))
        val providers = JSONObject()
        for ((id, text) in data.providers) {
            providers.put(
                id,
                JSONObject()
                    .put("kind", data.providerKinds[id] ?: "")
                    .put("data", JSONObject(text))
            )
        }
        o.put("providers", providers)
        o.put("skipped", JSONArray(data.skipped))
        o.put("totalFileBytes", data.totalFileBytes)
        return o
    }

    fun completeFromJson(o: JSONObject): BackupCompleteData {
        val files = ArrayList<BackupFileEntry>()
        o.optJSONArray("files")?.let { arr ->
            for (i in 0 until arr.length()) {
                val f = arr.optJSONObject(i) ?: continue
                val path = f.optString("path")
                if (path.isBlank()) continue
                files.add(
                    BackupFileEntry(
                        path = path,
                        kindId = f.optString("kind"),
                        sizeBytes = f.optLong("size"),
                        sha256 = f.optString("sha256"),
                        modifiedAt = f.optLong("modifiedAt"),
                        base64 = f.optString("base64")
                    )
                )
            }
        }
        val rawPrefs = ArrayList<BackupRawPref>()
        o.optJSONArray("rawPrefs")?.let { arr ->
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                if (p.optString("file").isBlank() ||
                    p.optString("key").isBlank()
                ) {
                    continue
                }
                rawPrefs.add(
                    BackupRawPref(
                        file = p.optString("file"),
                        kindId = p.optString("kind"),
                        key = p.optString("key"),
                        type = p.optString("type", "string"),
                        value = p.optString("value")
                    )
                )
            }
        }
        val rawDbRows = ArrayList<BackupRawDbRow>()
        o.optJSONArray("rawDbRows")?.let { arr ->
            for (i in 0 until arr.length()) {
                val row = arr.optJSONObject(i) ?: continue
                val table = row.optString("table")
                if (table.isBlank()) continue
                val values = LinkedHashMap<String, Pair<String, String>>()
                row.optJSONObject("values")?.let { v ->
                    for (column in v.keys()) {
                        val typed = v.optJSONObject(column) ?: continue
                        values[column] = typed.optString("t", "string") to
                            typed.optString("v")
                    }
                }
                rawDbRows.add(
                    BackupRawDbRow(table, row.optString("kind"), values)
                )
            }
        }
        val providers = LinkedHashMap<String, String>()
        val providerKinds = LinkedHashMap<String, String>()
        o.optJSONObject("providers")?.let { p ->
            for (id in p.keys()) {
                val entry = p.optJSONObject(id) ?: continue
                val data = entry.optJSONObject("data") ?: continue
                providers[id] = data.toString()
                providerKinds[id] = entry.optString("kind")
            }
        }
        val skipped = ArrayList<String>()
        o.optJSONArray("skipped")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optString(i).takeIf { it.isNotBlank() }
                    ?.let { skipped.add(it) }
            }
        }
        return BackupCompleteData(
            files, rawPrefs, rawDbRows, providers, providerKinds, skipped
        )
    }

    fun secretsToJson(secrets: BackupSecretsData): JSONObject {
        val o = JSONObject()
        o.put("codes", JSONArray(secrets.codes.map { c ->
            JSONObject()
                .put("label", c.label).put("kind", c.kind)
                .put("payload", c.payload).put("note", c.note)
                .put("created", c.created).put("lastUsed", c.lastUsed)
                .put("uses", c.uses)
        }))
        if (secrets.pinHashBase64.isNotBlank()) {
            o.put("pinSalt", secrets.pinSaltBase64)
            o.put("pinHash", secrets.pinHashBase64)
        }
        return o
    }

    fun secretsFromJson(o: JSONObject): BackupSecretsData {
        val codes = ArrayList<BackupSecretsData.Code>()
        o.optJSONArray("codes")?.let { arr ->
            for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                if (c.optString("label").isBlank() &&
                    c.optString("payload").isBlank()
                ) {
                    continue
                }
                codes.add(
                    BackupSecretsData.Code(
                        label = c.optString("label"),
                        kind = c.optInt("kind"),
                        payload = c.optString("payload"),
                        note = c.optString("note"),
                        created = c.optLong("created"),
                        lastUsed = c.optLong("lastUsed"),
                        uses = c.optInt("uses")
                    )
                )
            }
        }
        return BackupSecretsData(
            codes = codes,
            pinSaltBase64 = o.optString("pinSalt"),
            pinHashBase64 = o.optString("pinHash")
        )
    }
}
