package com.audiobook.reader.book

/**
 * Finds the chapters an audiobook leaves out: front matter (cover, title page, copyright, contents,
 * "Also by" lists, praise) and back matter (about the author, index, notes,
 * newsletter sign-ups, previews of other books). Rules only, no network. Prefaces, forewords,
 * introductions, prologues, epilogues, dedications and epigraphs are part of the book and are kept.
 */
object BookMatter {
    private fun title(vararg words: String) = Regex("""^(${words.joinToString("|")})$""", RegexOption.IGNORE_CASE)

    /** Matched anywhere in the book. */
    private val ALWAYS = title(
        "cover", "cover page", "front cover", "back cover", "title", "title page", "half[ -]?title( page)?", "frontispiece",
        "copyright", "copyright page", "copyright notice", "imprint", "colophon", "legal notice", "permissions", "credits",
        "contents", "table of contents", "toc", "landmarks", "list of (illustrations|figures|maps|tables)",
        "(also|other books|books|more books|other titles|also available) by .{1,80}", "also by", "by the same author", "other books",
        "praise( for .{1,80})?", "advance praise( for .{1,80})?", "reviews",
        "about the authors?", "about the publisher", "about the translator", "a note on the author", "meet the author",
        "newsletter", "sign up( for .{0,60})?", "join our mailing list", "stay in touch", "connect with .{1,60}",
        "(a |an )?(preview|excerpt|sneak peek|teaser)( of| from)? .{0,80}", "(read|turn the page for) (an excerpt|a preview|more).{0,80}",
        "(reading group|book club) (guide|questions|discussion).{0,40}", "discussion questions", "questions for discussion",
        "the full project gutenberg licen[cs]e", "project gutenberg.{0,60}",
    )

    /** Matched only in the last third of the book, where they are reference material rather than text. */
    private val BACK = title(
        "index", "notes", "endnotes", "footnotes", "notes and sources", "sources", "bibliography", "references",
        "further reading", "selected bibliography", "glossary", "acknowledg(e)?ments", "author'?s note", "licen[cs]e",
    )

    private val COPYRIGHT_TEXT = Regex("""all rights reserved|\bisbn[-: ]|copyright\s*(©|\(c\)|\d{4})|library of congress""", RegexOption.IGNORE_CASE)

    /** Strips "Chapter 3:", "3.", "III -" and similar numbering before matching. */
    private fun clean(t: String) = t.trim().trim('*', '_', '.', ' ').replace(Regex("""^((chapter|part)\s+)?([0-9]+|[ivxlc]+)[.:)\s-]+""", RegexOption.IGNORE_CASE), "").trim()

    /** true = leave this chapter out of the audiobook. */
    fun skipped(content: BookContent): BooleanArray {
        val chapters = content.chapters
        val n = chapters.size
        val out = BooleanArray(n)
        if (n < 2) return out
        val titles = chapters.map { clean(it.title).lowercase() }.toSet()
        for ((i, ch) in chapters.withIndex()) {
            val t = clean(ch.title)
            val words = ch.paragraphs.sumOf { p -> p.count { it == ' ' } + 1 }
            val nearEdge = i < maxOf(3, n / 5) || i >= n - maxOf(3, n / 5)
            out[i] = ALWAYS.matches(t) ||
                (i >= n * 2 / 3 && BACK.matches(t)) ||
                (nearEdge && words < 300 && ch.paragraphs.any { COPYRIGHT_TEXT.containsMatchIn(it) }) ||
                (i < 3 && words < 40 && ch.paragraphs.any { it.trim().equals(content.title.trim(), ignoreCase = true) }) || // title page
                looksLikeContents(ch, titles)
        }
        // Never drop most of a book: if the rules would remove more than 30 % of the words, keep everything.
        val total = chapters.sumOf { c -> c.paragraphs.sumOf { it.length } }.coerceAtLeast(1)
        val dropped = chapters.withIndex().filter { out[it.index] }.sumOf { (_, c) -> c.paragraphs.sumOf { it.length } }
        if (dropped > total * 0.3 || out.all { it }) return BooleanArray(n)
        return out
    }

    /** A table of contents not titled as one: many short lines, most of them other chapters' titles. */
    private fun looksLikeContents(ch: Chapter, titles: Set<String>): Boolean {
        val ps = ch.paragraphs
        if (ps.size < 5 || ps.sumOf { it.length } / ps.size > 60) return false
        val hits = ps.count { p ->
            val c = clean(p.replace(Regex("""[\s.·]*\d+$"""), "")).lowercase()
            c in titles || Regex("""^(chapter|part|book)\s+\S+""", RegexOption.IGNORE_CASE).containsMatchIn(c)
        }
        return hits >= ps.size * 0.6
    }

    fun label(content: BookContent, skipped: BooleanArray): List<String> =
        content.chapters.withIndex().filter { skipped[it.index] }.map { it.value.title }
}
