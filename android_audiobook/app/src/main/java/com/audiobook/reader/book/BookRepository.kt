package com.audiobook.reader.book

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.util.UUID

object BookRepository {
    private lateinit var ctx: Context
    private val _books = MutableStateFlow<List<BookMeta>>(emptyList())
    val books: StateFlow<List<BookMeta>> = _books
    private val _positions = MutableStateFlow<Map<String, Int>>(emptyMap())
    val positions: StateFlow<Map<String, Int>> = _positions

    private val prefs by lazy { ctx.getSharedPreferences("positions", Context.MODE_PRIVATE) }
    private val booksDir get() = File(ctx.filesDir, "books").apply { mkdirs() }
    private val indexFile get() = File(ctx.filesDir, "library.json")

    fun init(context: Context) {
        ctx = context.applicationContext
        _books.value = loadIndex()
        _positions.value = prefs.all.mapNotNull { (k, v) -> (v as? Int)?.let { k to it } }.toMap()
    }

    private fun loadIndex(): List<BookMeta> = try {
        if (!indexFile.exists()) emptyList() else {
            val arr = JSONArray(indexFile.readText())
            (0 until arr.length()).map { BookMeta.fromJson(arr.getJSONObject(it)) }
        }
    } catch (_: Exception) {
        emptyList()
    }

    @Synchronized
    private fun saveIndex(list: List<BookMeta>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        val tmp = File(indexFile.path + ".tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(indexFile)
        _books.value = list
    }

    private const val COVER = "cover.jpg"

    /** The book's own cover as a JPEG (EPUBs imported since covers are kept), or null. */
    fun cover(id: String): ByteArray? = File(File(booksDir, id), COVER).takeIf { it.isFile }?.readBytes()

    fun position(id: String): Int = _positions.value[id] ?: 0

    fun savePosition(id: String, segment: Int) {
        if (_positions.value[id] == segment) return
        prefs.edit().putInt(id, segment).apply()
        _positions.value = _positions.value + (id to segment)
    }

    fun touch(id: String) {
        saveIndex(_books.value.map { if (it.id == id) it.copy(lastOpened = System.currentTimeMillis()) else it })
    }

    fun delete(id: String) {
        File(booksDir, id).deleteRecursively()
        prefs.edit().remove(id).apply()
        _positions.value = _positions.value - id
        saveIndex(_books.value.filterNot { it.id == id })
    }

    suspend fun load(id: String): LoadedBook = withContext(Dispatchers.IO) {
        val meta = _books.value.first { it.id == id }
        val content = BookContent.fromJson(File(File(booksDir, id), "content.json").readText())
        LoadedBook(meta, content)
    }

    private fun displayName(uri: Uri): String {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { return it }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "Book"
    }

    private fun detectFormat(name: String, mime: String?, head: ByteArray): String {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".epub") || mime == "application/epub+zip" -> "epub"
            lower.endsWith(".pdf") || mime == "application/pdf" -> "pdf"
            head.size >= 4 && head[0] == '%'.code.toByte() && head[1] == 'P'.code.toByte() && head[2] == 'D'.code.toByte() -> "pdf"
            head.size >= 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() -> "epub"
            else -> "txt"
        }
    }

    /** Copies the document, extracts its text and adds it to the library. */
    suspend fun import(uri: Uri, onProgress: (String) -> Unit): BookMeta = withContext(Dispatchers.IO) {
        val name = displayName(uri)
        val mime = ctx.contentResolver.getType(uri)
        importStream(name, mime, onProgress) { ctx.contentResolver.openInputStream(uri) ?: error("Cannot open the file") }
    }

    /** Adds a file that is already on the phone (a downloaded book); the file is left in place. */
    suspend fun importFile(file: File, name: String, onProgress: (String) -> Unit): BookMeta = withContext(Dispatchers.IO) {
        importStream(name, null, onProgress) { file.inputStream() }
    }

    /**
     * The first time the app starts, puts a book in the library so there is something to listen to
     * straight away (Alice's Adventures in Wonderland, Project Gutenberg #11, public domain). Only
     * once: if the user removes it, it stays removed.
     */
    suspend fun addStarterBook() = withContext(Dispatchers.IO) {
        val p = ctx.getSharedPreferences("library", Context.MODE_PRIVATE)
        if (p.getBoolean("starterAdded", false)) return@withContext
        try {
            if (_books.value.isEmpty()) importStream("alice.epub", "application/epub+zip", {}) { ctx.assets.open("books/alice.epub") }
            p.edit().putBoolean("starterAdded", true).apply()
        } catch (e: Throwable) {
            android.util.Log.w("BookRepository", "starter book", e)
        }
    }

    private fun importStream(name: String, mime: String?, onProgress: (String) -> Unit, open: () -> java.io.InputStream): BookMeta {
        val id = UUID.randomUUID().toString()
        val dir = File(booksDir, id).apply { mkdirs() }
        try {
            onProgress("Copying $name")
            val src = File(dir, "source")
            open().use { input -> src.outputStream().use { input.copyTo(it) } }
            val head = src.inputStream().use { s -> ByteArray(8).also { s.read(it) } }
            val format = detectFormat(name, mime, head)
            onProgress("Extracting text")
            val fallbackTitle = name.substringBeforeLast('.').replace('_', ' ')
            val content = BookParser.parse(src, format, fallbackTitle, onProgress)
            onProgress("Preparing sentences")
            val loaded = LoadedBook(
                BookMeta(id, content.title, content.author, format, System.currentTimeMillis(), System.currentTimeMillis(), 0),
                content,
            )
            if (loaded.segments.isEmpty()) error("No readable text found")
            File(dir, "content.json").writeText(content.toJson())
            if (format == "epub") {
                BookParser.epubCover(src)?.let { com.audiobook.reader.export.Cover.normalize(it) }?.let { File(dir, COVER).writeBytes(it) }
            }
            src.delete()
            val meta = loaded.meta.copy(totalSegments = loaded.segments.size)
            saveIndex(listOf(meta) + _books.value)
            return meta
        } catch (e: Throwable) {
            dir.deleteRecursively()
            throw e
        }
    }
}
