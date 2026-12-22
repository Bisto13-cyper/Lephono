package com.lephono.bisto

import com.lephono.bisto.data.NotesStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesStoreTest {

    private fun note(
        id: String,
        title: String = "",
        body: String = "",
        createdAt: Long = 0,
        updatedAt: Long = 0,
        pinned: Boolean = false,
        contactName: String = "",
        number: String = ""
    ) = NotesStore.Note(
        id = id, title = title, body = body,
        createdAt = createdAt, updatedAt = updatedAt,
        pinned = pinned, contactName = contactName, number = number
    )

    @Test
    fun pinnedFirstThenMostRecentlyUpdated() {
        val notes = listOf(
            note("a", updatedAt = 300),
            note("b", updatedAt = 100, pinned = true),
            note("c", updatedAt = 200),
            note("d", updatedAt = 50, pinned = true)
        )
        assertEquals(listOf("b", "d", "a", "c"), NotesStore.sorted(notes).map { it.id })
    }

    @Test
    fun searchMatchesTitleBodyNameAndNumberCaseInsensitively() {
        val notes = listOf(
            note("a", title = "Shopping", body = "milk"),
            note("b", title = "Call", contactName = "Ahmed", number = "01001234567"),
            note("c", title = "Other", body = "nothing")
        )
        assertEquals(listOf("a"), NotesStore.filter(notes, "MILK").map { it.id })
        assertEquals(listOf("b"), NotesStore.filter(notes, "ahmed").map { it.id })
        assertEquals(listOf("b"), NotesStore.filter(notes, "0100").map { it.id })
        assertEquals(3, NotesStore.filter(notes, "  ").size)
        assertTrue(NotesStore.filter(notes, "zzz").isEmpty())
    }

    @Test
    fun upsertReplacesByIdAndAppendsNew() {
        val start = listOf(note("a", title = "old"), note("b"))
        val replaced = NotesStore.upserted(start, note("a", title = "new"))
        assertEquals(2, replaced.size)
        assertEquals("new", replaced.first { it.id == "a" }.title)
        val appended = NotesStore.upserted(replaced, note("c"))
        assertEquals(listOf("a", "b", "c"), appended.map { it.id })
    }

    @Test
    fun shareTextJoinsTitleBodyAndLink() {
        val text = NotesStore.shareText(
            note(
                "a", title = "Title", body = "Body",
                contactName = "Ahmed", number = "0100"
            )
        )
        assertEquals("Title\n\nBody\n\nAhmed · 0100", text)
        assertEquals("", NotesStore.shareText(note("b")))
    }
}
