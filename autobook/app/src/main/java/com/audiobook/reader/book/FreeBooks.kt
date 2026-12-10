package com.audiobook.reader.book

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.coroutines.coroutineContext

/** A book from Project Gutenberg. */
data class FreeBook(
    val id: Int,
    val title: String,
    val author: String,
) {
    val epubUrl get() = "https://www.gutenberg.org/ebooks/$id.epub3.images"
    val coverUrl get() = "https://www.gutenberg.org/cache/epub/$id/pg$id.cover.medium.jpg"
}

data class FreeBookPage(val books: List<FreeBook>, val next: String?)

/**
 * Search and download public-domain books from Project Gutenberg's own catalogue (its OPDS
 * search feed: fast and run by Gutenberg itself). English books only.
 */
object FreeBooks {
    private const val SITE = "https://www.gutenberg.org"
    private const val UA = "AutoBook/1.0 (Android audiobook reader)"

    /** [query] blank = the most downloaded books. */
    suspend fun search(query: String): FreeBookPage {
        val q = query.trim().replace(Regex("\\s+"), " ")
        val url = "$SITE/ebooks/search.opds/?" +
            (if (q.isEmpty()) "sort_order=downloads&" else "") + "query=" + URLEncoder.encode("$q l.en".trim(), "UTF-8")
        return page(url)
    }

    suspend fun page(url: String): FreeBookPage = withContext(Dispatchers.IO) {
        get(url).use { parse(it) }
    }

    /**
     * Reads an OPDS (Atom) page: the book entries and the link to the next page. Plain javax.xml
     * (no Android classes), so it is unit-tested on the JVM. DTDs and external entities are off.
     */
    internal fun parse(input: java.io.InputStream): FreeBookPage {
        val f = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            isExpandEntityReferences = false
        }
        val root = f.newDocumentBuilder().parse(input).documentElement
        fun org.w3c.dom.Element.child(name: String): String? {
            val l = getElementsByTagName(name)
            return if (l.length > 0) l.item(0).textContent else null
        }
        val books = ArrayList<FreeBook>()
        var next: String? = null
        val kids = root.childNodes
        for (i in 0 until kids.length) {
            val n = kids.item(i) as? org.w3c.dom.Element ?: continue
            when (n.tagName) {
                "link" -> if (n.getAttribute("rel") == "next") {
                    next = n.getAttribute("href").let { if (it.startsWith("/")) SITE + it else it }.takeIf { it.startsWith("$SITE/") }
                }
                "entry" -> {
                    val m = Regex("/ebooks/(\\d+)\\.opds$").find(n.child("id") ?: "") ?: continue
                    val author = (n.child("content") ?: "").trim().takeUnless { Regex("^[\\d,]+ downloads?$").matches(it) } ?: ""
                    val title = (n.child("title") ?: "").replace(Regex("\\s+"), " ").trim()
                    if (title.isNotEmpty()) books += FreeBook(m.groupValues[1].toInt(), title, author)
                }
            }
        }
        return FreeBookPage(books, next)
    }

    /** Downloads the EPUB into the cache; [onProgress] gets bytes done and total (-1 if unknown). */
    suspend fun download(context: Context, book: FreeBook, onProgress: (Long, Long) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "free-books").apply { mkdirs() }
        val out = File(dir, "pg${book.id}.epub")
        val conn = open(book.epubUrl)
        try {
            val total = conn.contentLengthLong
            var done = 0L
            conn.inputStream.use { input ->
                out.outputStream().use { os ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        os.write(buf, 0, n)
                        done += n
                        onProgress(done, total)
                    }
                }
            }
        } catch (e: Throwable) {
            out.delete(); throw e
        } finally {
            conn.disconnect()
        }
        out
    }

    private val covers = LruCache<String, Bitmap>(60)

    suspend fun cover(url: String): Bitmap? {
        covers.get(url)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val bytes = get(url).use { it.readBytes() }
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            }.getOrNull()?.also { covers.put(url, it) }
        }
    }

    private fun get(url: String) = open(url).inputStream

    private fun open(url: String): HttpURLConnection {
        var u = url
        repeat(5) {
            val c = (URL(u).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000; readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", UA)
            }
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: error("Redirect without a location")
                c.disconnect()
                u = URL(URL(u), loc).toString()
                if (!u.startsWith("https://")) error("Refused an insecure link")
                return@repeat
            }
            if (code != 200) { c.disconnect(); error("The server answered $code") }
            return c
        }
        error("Too many redirects")
    }
}
