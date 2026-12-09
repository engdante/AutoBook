package com.audiobook.reader.book

import org.json.JSONArray
import org.json.JSONObject

data class Chapter(val title: String, val paragraphs: List<String>)

data class BookContent(val title: String, val author: String, val chapters: List<Chapter>) {
    fun toJson(): String {
        val o = JSONObject()
        o.put("title", title)
        o.put("author", author)
        val chs = JSONArray()
        for (c in chapters) {
            val co = JSONObject()
            co.put("title", c.title)
            co.put("paragraphs", JSONArray(c.paragraphs))
            chs.put(co)
        }
        o.put("chapters", chs)
        return o.toString()
    }

    companion object {
        fun fromJson(s: String): BookContent {
            val o = JSONObject(s)
            val chs = o.getJSONArray("chapters")
            val chapters = (0 until chs.length()).map { i ->
                val co = chs.getJSONObject(i)
                val ps = co.getJSONArray("paragraphs")
                Chapter(co.getString("title"), (0 until ps.length()).map { ps.getString(it) })
            }
            return BookContent(o.optString("title"), o.optString("author"), chapters)
        }
    }
}

data class BookMeta(
    val id: String,
    val title: String,
    val author: String,
    val format: String,
    val addedAt: Long,
    val lastOpened: Long,
    val totalSegments: Int,
) {
    fun toJson() = JSONObject().apply {
        put("id", id); put("title", title); put("author", author); put("format", format)
        put("addedAt", addedAt); put("lastOpened", lastOpened); put("totalSegments", totalSegments)
    }

    companion object {
        fun fromJson(o: JSONObject) = BookMeta(
            id = o.getString("id"),
            title = o.optString("title"),
            author = o.optString("author"),
            format = o.optString("format"),
            addedAt = o.optLong("addedAt"),
            lastOpened = o.optLong("lastOpened"),
            totalSegments = o.optInt("totalSegments"),
        )
    }
}

/** One spoken unit, usually a sentence. */
data class Segment(
    val text: String,
    val chapter: Int,
    /** Global paragraph index across the whole book. */
    val paragraph: Int,
    val endsParagraph: Boolean,
    val endsChapter: Boolean,
    /** A scene break ("* * *") follows. */
    val breakAfter: Boolean = false,
)

/** A paragraph as the reader shows it: its sentences are segments [firstSegment, lastSegment]. */
data class ParagraphRef(val chapter: Int, val firstSegment: Int, val lastSegment: Int)

class LoadedBook(val meta: BookMeta, val content: BookContent) {
    val segments: List<Segment>
    val paragraphs: List<ParagraphRef>
    /** Index of the first segment of each chapter (-1 when a chapter is empty). */
    val chapterStarts: IntArray

    init {
        val segs = ArrayList<Segment>()
        val paras = ArrayList<ParagraphRef>()
        val starts = IntArray(content.chapters.size) { -1 }
        content.chapters.forEachIndexed { ci, ch ->
            // Paragraphs with no words ("* * *", "#", "~") are scene breaks: remembered as a longer pause.
            val chapterSentences = ArrayList<List<String>>()
            val breaks = HashSet<Int>()
            for (p in ch.paragraphs) {
                val s = Segmenter.split(p)
                if (s.isNotEmpty()) chapterSentences += s
                else if (p.isNotBlank() && chapterSentences.isNotEmpty()) breaks += chapterSentences.lastIndex
            }
            chapterSentences.forEachIndexed { pi, sentences ->
                val first = segs.size
                if (starts[ci] < 0) starts[ci] = first
                sentences.forEachIndexed { si, s ->
                    val lastInPara = si == sentences.lastIndex
                    segs += Segment(
                        text = s,
                        chapter = ci,
                        paragraph = paras.size,
                        endsParagraph = lastInPara,
                        endsChapter = lastInPara && pi == chapterSentences.lastIndex,
                        breakAfter = lastInPara && pi in breaks,
                    )
                }
                paras += ParagraphRef(ci, first, segs.size - 1)
            }
        }
        segments = segs
        paragraphs = paras
        chapterStarts = starts
    }

    /** Chapters an audiobook leaves out (copyright, contents, about the author, …): see [BookMatter]. */
    val skipped: BooleanArray by lazy { BookMatter.skipped(content) }

    /** Where reading starts in a book never opened before: past the front matter. */
    val firstContentSegment: Int
        get() = chapterStarts.withIndex().firstOrNull { it.value >= 0 && !skipped[it.index] }?.value ?: 0
}
