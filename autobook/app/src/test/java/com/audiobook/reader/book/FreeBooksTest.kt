package com.audiobook.reader.book

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeBooksTest {
    private fun page(xml: String) = FreeBooks.parse(xml.byteInputStream())

    /** A real page of Gutenberg's OPDS search (query "carroll l.en", saved 2026-12-10). */
    @Test
    fun parsesRealGutenbergPage() {
        val p = javaClass.classLoader!!.getResourceAsStream("opds-carroll.xml").use { FreeBooks.parse(it) }
        assertEquals(25, p.books.size)
        val alice = p.books.first()
        assertEquals(11, alice.id)
        assertEquals("Alice's Adventures in Wonderland", alice.title)
        assertEquals("Lewis Carroll", alice.author)
        assertEquals("https://www.gutenberg.org/ebooks/11.epub3.images", alice.epubUrl)
        assertEquals("https://www.gutenberg.org/cache/epub/11/pg11.cover.medium.jpg", alice.coverUrl)
        // a title with a line break inside is made one line
        assertTrue(p.books.any { it.title == "Alice's Adventures Under Ground" })
        // an entry whose content is a download count has no author
        assertTrue(p.books.any { it.id == 10643 && it.author == "" })
        assertEquals("https://www.gutenberg.org/ebooks/search.opds/?query=carroll+l.en&start_index=26", p.next)
    }

    @Test
    fun skipsEntriesThatAreNotBooksAndForeignNextLinks() {
        val p = page(
            """<?xml version="1.0" encoding="utf-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <link rel="next" href="http://evil.example/next"/>
              <entry><id>https://www.gutenberg.org/ebooks/author/7.opds</id><title>Carroll, Lewis</title></entry>
              <entry><id>https://www.gutenberg.org/ebooks/12.opds</id><title>Through the Looking-Glass</title><content type="text">Lewis Carroll</content></entry>
              <entry><id>https://www.gutenberg.org/ebooks/13.opds</id><title>  </title></entry>
            </feed>""",
        )
        assertEquals(listOf(12), p.books.map { it.id })
        assertNull(p.next)
    }

    @Test(expected = Exception::class)
    fun refusesDoctype() {
        page("""<?xml version="1.0"?><!DOCTYPE feed [<!ENTITY x SYSTEM "file:///etc/passwd">]><feed><entry><id>&x;</id></entry></feed>""")
    }
}
