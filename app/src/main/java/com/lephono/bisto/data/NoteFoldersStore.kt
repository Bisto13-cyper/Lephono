package com.lephono.bisto.data

import android.content.Context
import com.lephono.bisto.core.NoteFoldersCore
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Note folder definitions (#27, 1.9.28). The assignment itself lives
 * on each note (NotesStore.Note.folderId, already carried by the
 * Notes backup section); this store holds only id/name/createdAt.
 *
 * Deleting a folder unassigns its notes (contact links and pins
 * untouched) — notes are never deleted with a folder.
 *
 * Backup/wipe: [exportJson]/[importJson] for the coordinator's
 * backup section; the Memory wipe clears the prefs file wholesale
 * (no alarms to cancel).
 */
object NoteFoldersStore {

    private const val PREFS = "lephono_note_folders"
    private const val KEY_FOLDERS = "folders"

    private fun prefs(context: Context) =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(context: Context): List<NoteFoldersCore.Folder> =
        NoteFoldersCore.sortedFolders(
            decode(prefs(context).getString(KEY_FOLDERS, null))
        )

    private fun store(context: Context, folders: List<NoteFoldersCore.Folder>) {
        prefs(context).edit().putString(KEY_FOLDERS, encode(folders)).apply()
    }

    /** Create a folder; null when the name is blank or taken. */
    fun create(
        context: Context,
        name: String,
        now: Long = System.currentTimeMillis()
    ): NoteFoldersCore.Folder? {
        val folders = all(context)
        if (!NoteFoldersCore.nameValid(name, folders)) return null
        val folder = NoteFoldersCore.Folder(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            createdAt = now
        )
        store(context, folders + folder)
        return folder
    }

    /** Rename; false when the name is blank or taken by another folder. */
    fun rename(context: Context, id: String, name: String): Boolean {
        val folders = all(context)
        if (!NoteFoldersCore.nameValid(name, folders, exceptId = id)) {
            return false
        }
        store(
            context,
            folders.map {
                if (it.id == id) it.copy(name = name.trim()) else it
            }
        )
        return true
    }

    /** Delete the folder; its notes become unfiled, never deleted. */
    fun delete(context: Context, id: String) {
        store(context, all(context).filter { it.id != id })
        val notes = NotesStore.all(context)
        val unassigned = NoteFoldersCore.unassignFolder(notes, id)
        if (unassigned != notes) {
            for (note in unassigned) {
                if (notes.firstOrNull { it.id == note.id }?.folderId !=
                    note.folderId
                ) {
                    NotesStore.upsert(context, note)
                }
            }
        }
    }

    // ---- Backup codec (coordinator wires into Backup.kt) ---------------

    fun exportJson(context: Context): String = encode(all(context))

    fun importJson(context: Context, raw: String): Int {
        val folders = decode(raw)
        store(context, folders)
        return folders.size
    }

    fun encode(folders: List<NoteFoldersCore.Folder>): String {
        val array = JSONArray()
        for (folder in folders) {
            array.put(
                JSONObject()
                    .put("id", folder.id)
                    .put("name", folder.name)
                    .put("createdAt", folder.createdAt)
            )
        }
        return array.toString()
    }

    fun decode(raw: String?): List<NoteFoldersCore.Folder> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val out = ArrayList<NoteFoldersCore.Folder>(array.length())
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val id = o.optString("id")
                val name = o.optString("name")
                if (id.isBlank() || name.isBlank()) continue
                out.add(
                    NoteFoldersCore.Folder(
                        id = id,
                        name = name,
                        createdAt = o.optLong("createdAt")
                    )
                )
            }
            out
        } catch (t: Throwable) {
            emptyList()
        }
    }
}
