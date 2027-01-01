package com.lephono.bisto.core

import com.lephono.bisto.data.NotesStore

/**
 * Pure logic for note folders (#27, 1.9.28).
 *
 * A folder is just a named bucket; a note carries its folder id
 * ("" = no folder). Pinning is orthogonal and already existed:
 * pinned notes stay on top inside every folder view and in the
 * all-notes view. Folder assignment never touches a note's contact
 * link — [assign] copies only the folder id.
 */
object NoteFoldersCore {

    data class Folder(
        val id: String,
        val name: String,
        val createdAt: Long
    )

    /** Selection sentinel: every note, whatever its folder. */
    const val ALL = "*all*"

    /** Selection sentinel: notes with no folder. */
    const val NO_FOLDER = ""

    /** Folders A–Z (case-insensitive), stable for equal names. */
    fun sortedFolders(folders: List<Folder>): List<Folder> =
        folders.sortedWith(
            compareBy<Folder> { it.name.lowercase() }
                .thenBy { it.createdAt }
        )

    /**
     * Notes shown for [selection] ([ALL], [NO_FOLDER], or a folder
     * id), pinned first then most recently updated — the same order
     * as the plain Notes list. A note whose folder was deleted reads
     * as no-folder here even before its stored id is cleaned up, so
     * it can never vanish from every view.
     */
    fun visible(
        notes: List<NotesStore.Note>,
        folders: List<Folder>,
        selection: String
    ): List<NotesStore.Note> {
        val known = folders.map { it.id }.toSet()
        val filtered = when (selection) {
            ALL -> notes
            NO_FOLDER -> notes.filter { it.folderId !in known }
            else -> notes.filter { it.folderId == selection }
        }
        return NotesStore.sorted(filtered)
    }

    /** Note count per folder id, plus [NO_FOLDER] for the unfiled. */
    fun counts(
        notes: List<NotesStore.Note>,
        folders: List<Folder>
    ): Map<String, Int> {
        val known = folders.map { it.id }.toSet()
        val out = HashMap<String, Int>()
        for (note in notes) {
            val key = if (note.folderId in known) note.folderId else NO_FOLDER
            out[key] = (out[key] ?: 0) + 1
        }
        return out
    }

    /** Move [note] to [folderId]; contact link and pin are preserved. */
    fun assign(note: NotesStore.Note, folderId: String): NotesStore.Note =
        note.copy(folderId = folderId)

    /** Notes with a deleted folder's id cleared (links preserved). */
    fun unassignFolder(
        notes: List<NotesStore.Note>,
        folderId: String
    ): List<NotesStore.Note> = notes.map {
        if (it.folderId == folderId) it.copy(folderId = "") else it
    }

    /** True when [name] can be a new/renamed folder name. */
    fun nameValid(
        name: String,
        folders: List<Folder>,
        exceptId: String = ""
    ): Boolean {
        val clean = name.trim()
        if (clean.isEmpty()) return false
        return folders.none {
            it.id != exceptId && it.name.trim().equals(clean, ignoreCase = true)
        }
    }
}
