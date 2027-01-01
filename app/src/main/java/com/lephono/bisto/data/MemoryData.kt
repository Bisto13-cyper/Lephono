package com.lephono.bisto.data

import android.content.Context
import android.media.MediaMetadataRetriever
import com.lephono.bisto.core.WipePlan
import com.lephono.bisto.platform.Diagnostics
import java.io.File

/**
 * Memory Management backend (enhancement Batch 7, spec §10):
 * recording inventory and the destructive storage actions.
 *
 * Honest platform limits, also stated in the UI:
 *  - Recordings listed here are only Lephono's own mic-side files in
 *    files/recordings. Android does not expose other apps' or the
 *    system's call recordings to Lephono.
 *  - An app cannot invoke Android's own "Clear data". [wipeAppData]
 *    removes everything Lephono itself controls — every
 *    SharedPreferences file, files/, external files, databases and
 *    cache — which is the same content Clear data would remove, but
 *    roles/permissions and system contacts/call log/SMS remain. The UI
 *    also deep-links to system App info for the true Clear data.
 *  - Nothing here runs on page open; callers gate behind warning +
 *    confirmation + authentication (see ui/screens/MemoryScreen).
 */
object MemoryData {

    data class RecordingItem(
        val path: String,
        val fileName: String,
        /** Call start (index) or recording start from the file name. */
        val dateMs: Long,
        val durationMs: Long,
        val sizeBytes: Long,
        val number: String,
        val indexed: Boolean
    )

    data class StorageInventory(
        val cacheBytes: Long,
        val filesBytes: Long,
        val prefsBytes: Long,
        val databaseBytes: Long,
        val externalBytes: Long,
        val recordingsBytes: Long,
        val recordingsCount: Int,
        val notesCount: Int,
        val savedThemesCount: Int
    ) {
        /** App data excluding cache, as Android roughly reports it. */
        val appDataBytes: Long
            get() = filesBytes + prefsBytes + databaseBytes + externalBytes
    }

    data class WipeReport(
        val bytesFreed: Long,
        val prefsFilesCleared: Int,
        val filesDeleted: Int
    )

    fun recordingsDir(context: Context): File =
        File(context.applicationContext.filesDir, "recordings")

    /**
     * Every mic-side recording on disk, merged with the CallExtras index
     * (number/call start) where present. Orphan files (index entry aged
     * out) still list, dated by their file name / mtime. Newest first.
     */
    fun recordings(context: Context): List<RecordingItem> {
        val app = context.applicationContext
        val index = CallExtras.allRecordings(app).associateBy { it.path }
        val files = recordingsDir(app).listFiles()
            ?.filter { it.isFile }
            ?: emptyList()
        val onDisk = files.map { file ->
            val meta = index[file.absolutePath]
            RecordingItem(
                path = file.absolutePath,
                fileName = file.name,
                dateMs = meta?.callStart?.takeIf { it > 0L }
                    ?: CallExtras.recordingStartFromPath(file.absolutePath)
                        .takeIf { it > 0L }
                    ?: file.lastModified(),
                durationMs = durationMs(file),
                sizeBytes = file.length(),
                number = meta?.number ?: "",
                indexed = meta != null
            )
        }
        // Index entries whose file is gone are not recordings any more;
        // they are omitted (and can be forgotten via deleteRecording).
        return onDisk.sortedByDescending { it.dateMs }
    }

    private fun durationMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION
            )?.toLongOrNull() ?: -1L
        } catch (t: Throwable) {
            -1L
        } finally {
            try {
                retriever.release()
            } catch (t: Throwable) {
            }
        }
    }

    /** Delete one recording file and forget its index entry. */
    fun deleteRecording(context: Context, path: String): Boolean {
        val app = context.applicationContext
        // Only ever delete inside our own recordings dir.
        val dir = recordingsDir(app).canonicalFile
        val file = File(path).canonicalFile
        if (file.parentFile != dir) return false
        val deleted = try {
            !file.exists() || file.delete()
        } catch (t: Throwable) {
            false
        }
        if (deleted) CallExtras.removeRecording(app, path)
        return deleted
    }

    fun inventory(context: Context): StorageInventory {
        val app = context.applicationContext
        val sizes = Diagnostics.storageSizes(app)
        return StorageInventory(
            cacheBytes = sizes.cacheBytes,
            filesBytes = sizes.filesBytes,
            prefsBytes = Diagnostics.dirSize(sharedPrefsDir(app)),
            databaseBytes = sizes.databaseBytes,
            externalBytes = sizes.externalBytes,
            recordingsBytes = sizes.recordingsBytes,
            recordingsCount = sizes.recordingsCount,
            notesCount = NotesStore.all(app).size,
            savedThemesCount = SavedThemes.all(app).size
        )
    }

    /** Cache only ([WipePlan.clearCache]); returns bytes freed. */
    fun clearCache(context: Context): Long =
        Diagnostics.clearCache(context.applicationContext)

    /**
     * In-app clear app data ([WipePlan.clearAppData]): clear and delete
     * every SharedPreferences file, delete contents of files/, external
     * files, no-backup files, code cache and cache, and delete the
     * database. The caller must have warned, confirmed and authenticated
     * first, and should offer an app restart afterwards — in-memory
     * state (settings flow, lock session) is stale until then.
     */
    fun wipeAppData(context: Context): WipeReport {
        val app = context.applicationContext
        // Item 6: cancel every armed reminder alarm first. The wipe
        // below clears the reminder stores (lephono_contact_meta,
        // lephono_notes incl. temporary reminder notes,
        // lephono_recent_activity call-back reminders — all plain
        // SharedPreferences files, cleared wholesale), but AlarmManager
        // would otherwise still fire ghost notifications for reminders
        // that no longer exist.
        ContactReminders.cancelAll(app)
        // 1.9.28: scheduled-SMS and activity-report alarms likewise;
        // their prefs stores are cleared wholesale below.
        try {
            ScheduledSmsStore.cancelAll(app)
        } catch (t: Throwable) {
        }
        try {
            ActivityReportStore.cancelAlarm(app)
        } catch (t: Throwable) {
        }
        val before = inventory(app).let { it.appDataBytes + it.cacheBytes }
        var prefsCleared = 0
        var filesDeleted = 0

        // 1) SharedPreferences: clear through the API first (so live
        //    holders see empty values, not stale ones), then remove files.
        val prefsDir = sharedPrefsDir(app)
        prefsDir?.listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".xml")) {
                val name = file.name.removeSuffix(".xml")
                try {
                    app.getSharedPreferences(name, Context.MODE_PRIVATE)
                        .edit().clear().commit()
                    prefsCleared++
                } catch (t: Throwable) {
                }
            }
        }
        filesDeleted += deleteContents(prefsDir)

        // 2) Database (styles/groups/codes/blocklist live there).
        try {
            if (app.deleteDatabase("lephono.db")) filesDeleted++
        } catch (t: Throwable) {
        }
        filesDeleted += deleteContents(app.getDatabasePath("lephono.db").parentFile)

        // 3) Files: notes/recordings/backups/group images/call backgrounds/
        //    photo overrides/diagnostics all live under filesDir.
        filesDeleted += deleteContents(app.filesDir)
        filesDeleted += deleteContents(app.getExternalFilesDir(null))
        filesDeleted += deleteContents(app.noBackupFilesDir)
        filesDeleted += deleteContents(app.codeCacheDir)

        // 4) Cache goes too, as with system Clear data.
        Diagnostics.clearCache(app)

        AppLock.lockAll()

        val after = inventory(app).let { it.appDataBytes + it.cacheBytes }
        return WipeReport(
            bytesFreed = (before - after).coerceAtLeast(0L),
            prefsFilesCleared = prefsCleared,
            filesDeleted = filesDeleted
        )
    }

    private fun sharedPrefsDir(context: Context): File? =
        File(context.applicationInfo.dataDir, "shared_prefs")

    private fun deleteContents(dir: File?): Int {
        if (dir == null || !dir.exists()) return 0
        var count = 0
        try {
            dir.listFiles()?.forEach { child ->
                try {
                    val ok = if (child.isDirectory) {
                        child.deleteRecursively()
                    } else {
                        child.delete()
                    }
                    if (ok) count++
                } catch (t: Throwable) {
                }
            }
        } catch (t: Throwable) {
        }
        return count
    }
}
