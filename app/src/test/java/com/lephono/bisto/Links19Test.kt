package com.lephono.bisto

import com.lephono.bisto.core.Group
import com.lephono.bisto.core.GroupSource
import com.lephono.bisto.core.Links
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinksTest {

    @Test
    fun bareHostGetsHttps() {
        assertEquals("https://example.com/path", Links.normalize("example.com/path"))
        assertEquals("https://www.example.com", Links.normalize("www.example.com"))
        assertEquals("https://example.com:8080/x", Links.normalize("example.com:8080/x"))
        assertEquals("https://example.com", Links.normalize("//example.com"))
    }

    @Test
    fun safeSchemesPassThrough() {
        assertEquals("https://example.com", Links.normalize("https://example.com"))
        assertEquals("http://example.com", Links.normalize("HTTP://example.com"))
        assertEquals("mailto:a@b.com", Links.normalize("a@b.com"))
        assertEquals("tel:+201012345678", Links.normalize("tel:+201012345678"))
        assertEquals("geo:30.04,31.24", Links.normalize("geo:30.04,31.24"))
    }

    @Test
    fun unsafeSchemesAreRefused() {
        assertNull(Links.normalize("javascript:alert(1)"))
        assertNull(Links.normalize("file:///etc/passwd"))
        assertNull(Links.normalize("intent://scan#Intent;scheme=zxing;end"))
        assertNull(Links.normalize("content://com.example/data"))
        assertNull(Links.normalize("data:text/html;base64,SGVsbG8="))
        assertNull(Links.normalize("vbscript:msgbox"))
        assertNull(Links.normalize("not a link"))
        assertNull(Links.normalize(""))
        assertNull(Links.normalize(null))
    }

    @Test
    fun dottedWordsAreNotLinks() {
        assertNull(Links.normalize("notes.txt"))
        assertNull(Links.normalize("1.9.0"))
        assertTrue(Links.find("version 1.9.0 is out, see notes.txt").isEmpty())
    }

    @Test
    fun findsLinksInMessageText() {
        val text = "Meet me, see (https://example.com/a?b=1), or www.example.org. " +
            "Mail a@b.com! Not javascript:alert(1) though."
        val found = Links.find(text)
        assertEquals(
            listOf(
                "https://example.com/a?b=1",
                "https://www.example.org",
                "mailto:a@b.com"
            ),
            found.map { it.url }
        )
        // Spans point at the visible link text, punctuation excluded.
        assertEquals(
            "https://example.com/a?b=1",
            text.substring(found[0].start, found[0].end)
        )
        assertEquals("www.example.org", text.substring(found[1].start, found[1].end))
    }

    @Test
    fun balancedBracketsStayInLink() {
        val found = Links.find("wiki https://example.com/A_(b) end")
        assertEquals(1, found.size)
        assertEquals("https://example.com/A_(b)", found[0].url)
    }
}

class GroupSourceTest {

    @Test
    fun lephonoGroupsAreLephono() {
        assertEquals(
            GroupSource.LEPHONO,
            Group.classifySource(false, null, null)
        )
    }

    @Test
    fun googleDeviceSimAndOther() {
        assertEquals(
            GroupSource.GOOGLE,
            Group.classifySource(true, "me@gmail.com", "com.google")
        )
        assertEquals(
            GroupSource.DEVICE,
            Group.classifySource(true, null, null)
        )
        assertEquals(
            GroupSource.DEVICE,
            Group.classifySource(true, "Phone", "vnd.sec.contact.phone")
        )
        assertEquals(
            GroupSource.SIM,
            Group.classifySource(true, "SIM", "com.android.contacts.sim")
        )
        assertEquals(
            GroupSource.OTHER,
            Group.classifySource(true, "Work", "com.example.work")
        )
    }

    @Test
    fun hideKeysSeparateIdSpaces() {
        assertEquals("sys:7", Group(7, "Family", true, 0).hideKey)
        assertEquals("my:7", Group(7, "Family", false, 0).hideKey)
    }
}
