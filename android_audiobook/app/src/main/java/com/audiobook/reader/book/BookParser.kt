package com.audiobook.reader.book

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.File
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipFile

object BookParser {

    fun parse(file: File, format: String, fallbackTitle: String, onProgress: (String) -> Unit = {}): BookContent =
        when (format) {
            "epub" -> parseEpub(file, fallbackTitle)
            "pdf" -> parsePdf(file, fallbackTitle, onProgress)
            else -> parseTxt(file, fallbackTitle)
        }

    // ---------------------------------------------------------------- TXT

    private val CHAPTER_HEADING = Regex(
        """^\s*((chapter|book|part|volume|act|canto)\s+([0-9]+|[ivxlcdm]+|(the\s+)?(one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty|thirty|forty|fifty|first|second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth|last)([\s-][a-z]+)?)\b([.:\s—-].{0,60})?|prologue|epilogue|introduction|preface|foreword|afterword)\s*$""",
        RegexOption.IGNORE_CASE,
    )

    /** "I. A SCANDAL IN BOHEMIA", "XII. THE END": a roman numeral followed by an upper-case title. */
    private val ROMAN_HEADING = Regex("""^\s*(ADVENTURE\s+)?[IVXLC]{1,7}\.\s+[A-Z0-9][A-Z0-9 ,.'’:;!?&-]{2,70}$""")

    private fun isHeading(p: String) = p.length < 80 && (CHAPTER_HEADING.matches(p) || ROMAN_HEADING.matches(p))

    private fun decode(bytes: ByteArray): String {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val text = try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            String(bytes, Charset.forName("windows-1252"))
        }
        return text.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n')
    }

    fun parseTxt(file: File, fallbackTitle: String): BookContent {
        var text = decode(file.readBytes())
        var title = fallbackTitle
        var author = ""

        // Project Gutenberg header and licence.
        Regex("""^Title:\s*(.+)$""", RegexOption.MULTILINE).find(text.take(5000))?.let { title = it.groupValues[1].trim() }
        Regex("""^Author:\s*(.+)$""", RegexOption.MULTILINE).find(text.take(5000))?.let { author = it.groupValues[1].trim() }
        Regex("""\*\*\*\s*START OF (THE|THIS) PROJECT GUTENBERG.*?\*\*\*""", RegexOption.IGNORE_CASE).find(text)?.let {
            text = text.substring(it.range.last + 1)
        }
        Regex("""\*\*\*\s*END OF (THE|THIS) PROJECT GUTENBERG""", RegexOption.IGNORE_CASE).find(text)?.let {
            text = text.substring(0, it.range.first)
        }

        val paragraphs = TextCleaner.paragraphsFromLines(text.split('\n'))
        return BookContent(title, author, chaptersFromParagraphs(paragraphs))
    }

    /** Splits plain paragraphs into chapters on heading lines, or into even sections when there are none. */
    private fun chaptersFromParagraphs(paragraphs: List<String>): List<Chapter> {
        val chapters = ArrayList<Chapter>()
        var title = "Beginning"
        var current = ArrayList<String>()
        var headings = 0
        for (p in paragraphs) {
            if (isHeading(p)) {
                headings++
                if (current.isNotEmpty()) chapters += Chapter(title, current)
                title = p.trim()
                current = arrayListOf(p.trim())
            } else {
                current += p
            }
        }
        if (current.isNotEmpty()) chapters += Chapter(title, current)
        if (headings >= 2) {
            // A table of contents produces a run of chapters that hold only their own heading:
            // fold them into the chapter before them.
            val merged = ArrayList<Chapter>()
            for (c in chapters) {
                val onlyHeading = c.paragraphs.size == 1 && isHeading(c.paragraphs[0])
                if (onlyHeading && merged.isNotEmpty()) {
                    val last = merged.removeAt(merged.lastIndex)
                    merged += last.copy(paragraphs = last.paragraphs + c.paragraphs)
                } else if (onlyHeading) {
                    merged += Chapter("Contents", c.paragraphs)
                } else {
                    merged += c
                }
            }
            return merged
        }
        return sections(paragraphs)
    }

    private fun sections(paragraphs: List<String>, targetChars: Int = 12_000): List<Chapter> {
        val out = ArrayList<Chapter>()
        var cur = ArrayList<String>()
        var len = 0
        for (p in paragraphs) {
            cur += p
            len += p.length
            if (len >= targetChars) {
                out += Chapter("Section ${out.size + 1}", cur)
                cur = ArrayList()
                len = 0
            }
        }
        if (cur.isNotEmpty()) out += Chapter("Section ${out.size + 1}", cur)
        if (out.size == 1) return listOf(out[0].copy(title = "Text"))
        return out
    }

    // ---------------------------------------------------------------- EPUB

    private val BLOCK_TAGS = setOf(
        "p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "li", "blockquote", "pre", "section", "article",
        "dd", "dt", "td", "th", "tr", "table", "ul", "ol", "dl", "figure", "figcaption", "header", "footer",
        "aside", "nav", "main", "body", "hr", "br",
    )

    /**
     * The cover image bytes of an EPUB: the EPUB 3 "cover-image" item, the EPUB 2 `<meta name="cover">`,
     * or an image item whose id or file name says "cover". Null when there is none.
     */
    fun epubCover(file: File): ByteArray? = runCatching {
        ZipFile(file).use { zip ->
            fun entry(path: String) = zip.getEntry(path) ?: zip.entries().asSequence().firstOrNull { it.name.equals(path, true) }
            val container = entry("META-INF/container.xml")?.let { e -> zip.getInputStream(e).use { decode(it.readBytes()) } } ?: return null
            val opfPath = Jsoup.parse(container, "", Parser.xmlParser()).selectFirst("rootfile")?.attr("full-path") ?: return null
            val opfDir = opfPath.substringBeforeLast('/', "")
            val opf = Jsoup.parse(entry(opfPath)?.let { e -> zip.getInputStream(e).use { decode(it.readBytes()) } } ?: return null, "", Parser.xmlParser())
            val images = opf.select("manifest > item").filter { it.attr("media-type").startsWith("image/") }
            val metaId = opf.select("metadata > meta").firstOrNull { it.attr("name") == "cover" }?.attr("content")
            val item = images.firstOrNull { "cover-image" in it.attr("properties").split(' ') }
                ?: images.firstOrNull { it.attr("id") == metaId }
                ?: images.firstOrNull { "cover" in it.attr("id").lowercase() || "cover" in it.attr("href").lowercase() }
                ?: return null
            val href = URLDecoder.decode(item.attr("href"), "UTF-8")
            val path = if (opfDir.isEmpty()) href else "$opfDir/$href"
            val normalized = ArrayList<String>().also { parts ->
                path.split('/').forEach { if (it == "..") { if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex) } else if (it.isNotEmpty() && it != ".") parts += it }
            }.joinToString("/")
            entry(normalized)?.let { e -> zip.getInputStream(e).use { it.readBytes() } }
        }
    }.getOrNull()

    fun parseEpub(file: File, fallbackTitle: String): BookContent {
        ZipFile(file).use { zip ->
            fun read(path: String): String? {
                val e = zip.getEntry(path) ?: zip.entries().asSequence().firstOrNull { it.name.equals(path, true) }
                return e?.let { zip.getInputStream(it).use { s -> decode(s.readBytes()) } }
            }

            val container = read("META-INF/container.xml") ?: error("Not an EPUB: container.xml missing")
            val opfPath = Jsoup.parse(container, "", Parser.xmlParser()).selectFirst("rootfile")?.attr("full-path")
                ?: error("EPUB has no package file")
            val opfDir = opfPath.substringBeforeLast('/', "")
            val opf = Jsoup.parse(read(opfPath) ?: error("Missing $opfPath"), "", Parser.xmlParser())

            fun resolve(base: String, href: String): String {
                val clean = URLDecoder.decode(href.substringBefore('#'), "UTF-8")
                val parts = ArrayList<String>()
                (if (base.isEmpty()) clean else "$base/$clean").split('/').forEach {
                    when (it) {
                        "", "." -> {}
                        ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                        else -> parts += it
                    }
                }
                return parts.joinToString("/")
            }

            val title = opf.select("metadata > *").firstOrNull { it.tagName().endsWith("title") }?.text()
                ?.takeIf { it.isNotBlank() } ?: fallbackTitle
            val author = opf.select("metadata > *").firstOrNull { it.tagName().endsWith("creator") }?.text() ?: ""

            data class Item(val href: String, val type: String, val props: String)
            val manifest = opf.select("manifest > item").associate {
                it.attr("id") to Item(resolve(opfDir, it.attr("href")), it.attr("media-type"), it.attr("properties"))
            }

            // Table of contents titles keyed by document path (EPUB 3 nav, else EPUB 2 NCX).
            val tocTitles = LinkedHashMap<String, String>()
            manifest.values.firstOrNull { "nav" in it.props.split(' ') }?.let { nav ->
                val navDir = nav.href.substringBeforeLast('/', "")
                read(nav.href)?.let { html ->
                    val doc = Jsoup.parse(html)
                    val tocNav = doc.select("nav").firstOrNull { n -> n.attr("epub:type") == "toc" } ?: doc.selectFirst("nav")
                    tocNav?.select("a[href]")?.forEach { a ->
                        val path = resolve(navDir, a.attr("href"))
                        if (a.text().isNotBlank()) tocTitles.putIfAbsent(path, a.text().trim())
                    }
                }
            }
            if (tocTitles.isEmpty()) {
                val ncxId = opf.selectFirst("spine")?.attr("toc")
                val ncx = manifest[ncxId] ?: manifest.values.firstOrNull { it.type == "application/x-dtbncx+xml" }
                ncx?.let { item ->
                    val ncxDir = item.href.substringBeforeLast('/', "")
                    read(item.href)?.let { xml ->
                        Jsoup.parse(xml, "", Parser.xmlParser()).select("navPoint").forEach { np ->
                            val label = np.selectFirst("navLabel > text")?.text()?.trim().orEmpty()
                            val src = np.selectFirst("content")?.attr("src").orEmpty()
                            if (label.isNotEmpty() && src.isNotEmpty()) tocTitles.putIfAbsent(resolve(ncxDir, src), label)
                        }
                    }
                }
            }

            val chapters = ArrayList<Chapter>()
            for (ref in opf.select("spine > itemref")) {
                val item = manifest[ref.attr("idref")] ?: continue
                if (!item.type.contains("html") && !item.href.endsWith("htm", true) && !item.href.endsWith("html", true)) continue
                val html = read(item.href) ?: continue
                val doc = Jsoup.parse(html)
                val paragraphs = htmlParagraphs(doc)
                if (paragraphs.isEmpty()) continue
                val heading = doc.select("h1, h2, h3").firstOrNull { it.text().isNotBlank() }?.text()?.trim()
                val chTitle = tocTitles[item.href] ?: heading ?: paragraphs.first().take(60)
                chapters += Chapter(chTitle.take(120), paragraphs)
            }
            if (chapters.isEmpty()) error("No readable text found in this EPUB")
            return BookContent(title, author, chapters)
        }
    }

    private fun htmlParagraphs(doc: Document): List<String> {
        val body = doc.body() ?: return emptyList()
        body.select("script, style, sup.noteref, a.noteref, rt, rp, #pg-header, #pg-footer, section.pg-boilerplate").remove()
        val out = ArrayList<String>()
        val sb = StringBuilder()

        fun flush() {
            val t = TextCleaner.normalizeSpaces(sb.toString())
            if (t.isNotEmpty() && t.any { it.isLetterOrDigit() }) out += t
            else if (TextCleaner.isSceneBreak(t)) TextCleaner.addSceneBreak(out)
            sb.setLength(0)
        }

        fun walk(el: Element) {
            for (node in el.childNodes()) {
                when (node) {
                    is org.jsoup.nodes.TextNode -> sb.append(node.wholeText)
                    is Element -> {
                        val tag = node.normalName()
                        if (tag in BLOCK_TAGS) {
                            flush()
                            walk(node)
                            flush()
                        } else if (tag == "hr") {
                            flush()
                            TextCleaner.addSceneBreak(out)
                        } else if (tag == "img") {
                            // skip images; alt text is rarely useful when read aloud
                        } else {
                            walk(node)
                        }
                    }
                }
            }
        }
        walk(body)
        flush()
        return out
    }

    // ---------------------------------------------------------------- PDF

    fun parsePdf(file: File, fallbackTitle: String, onProgress: (String) -> Unit): BookContent {
        PDDocument.load(file).use { doc ->
            val pages = doc.numberOfPages
            val info = doc.documentInformation
            val title = info?.title?.takeIf { it.isNotBlank() && it.length < 150 } ?: fallbackTitle
            val author = info?.author?.takeIf { it.isNotBlank() } ?: ""

            // Top-level bookmarks give chapter starts.
            val marks = ArrayList<Pair<Int, String>>()
            try {
                var item: PDOutlineItem? = doc.documentCatalog.documentOutline?.firstChild
                while (item != null) {
                    val page = item.findDestinationPage(doc)
                    if (page != null) {
                        val idx = doc.pages.indexOf(page)
                        if (idx >= 0 && item.title?.isNotBlank() == true) marks += idx to item.title.trim()
                    }
                    item = item.nextSibling
                }
            } catch (_: Exception) {
                marks.clear()
            }
            marks.sortBy { it.first }

            val stripper = PDFTextStripper().apply {
                sortByPosition = true
                paragraphStart = ""
                paragraphEnd = "\n\n"
                lineSeparator = "\n"
                pageEnd = "\n"
            }
            val pageLines = ArrayList<List<String>>(pages)
            for (p in 1..pages) {
                if (p % 5 == 1) onProgress("Reading PDF page $p of $pages")
                stripper.startPage = p
                stripper.endPage = p
                val text = try { stripper.getText(doc) } catch (_: Exception) { "" }
                pageLines += TextCleaner.dropPageNoise(text.split('\n'))
            }

            fun paragraphsOf(from: Int, to: Int): List<String> =
                TextCleaner.paragraphsFromLines((from until to).flatMap { pageLines[it] })

            val chapters = ArrayList<Chapter>()
            if (marks.size >= 2) {
                if (marks.first().first > 0) {
                    val front = paragraphsOf(0, marks.first().first)
                    if (front.isNotEmpty()) chapters += Chapter("Front matter", front)
                }
                marks.forEachIndexed { i, (start, t) ->
                    val end = if (i + 1 < marks.size) marks[i + 1].first else pages
                    if (end > start) {
                        val ps = paragraphsOf(start, end)
                        if (ps.isNotEmpty()) chapters += Chapter(t.take(120), ps)
                    }
                }
            } else {
                val step = 10
                var start = 0
                while (start < pages) {
                    val end = minOf(pages, start + step)
                    val ps = paragraphsOf(start, end)
                    if (ps.isNotEmpty()) chapters += Chapter("Pages ${start + 1}–$end", ps)
                    start = end
                }
            }
            if (chapters.isEmpty()) error("This PDF has no text layer (scanned images can't be read)")
            return BookContent(title, author, chapters)
        }
    }
}

object TextCleaner {
    private val SPACES = Regex("""[ \t  -​  　]+""")
    private val PAGE_NUMBER = Regex("""^\s*(page\s*)?\d{1,4}(\s*(of|/)\s*\d+)?\s*$""", RegexOption.IGNORE_CASE)

    // Gutenberg-style _italics_
    private val EMPHASIS = Regex("""(?<![\p{L}\d])_([^_\n]{1,200})_(?![\p{L}\d])""")

    /** "* * *", "#", "~~~", "• • •": a line that only separates two scenes. */
    private val SCENE_BREAK = Regex("""^[*#~•·◇◆❦⁂=_—–-](\s*[*#~•·◇◆❦⁂=_—–-]){0,9}$""")
    const val SCENE_BREAK_MARK = "* * *"

    fun isSceneBreak(line: String) = line.isNotEmpty() && line.length <= 30 && SCENE_BREAK.matches(line)

    /** Adds a scene-break paragraph, never at the start and never twice in a row. */
    fun addSceneBreak(out: MutableList<String>) {
        if (out.isNotEmpty() && out.last() != SCENE_BREAK_MARK) out += SCENE_BREAK_MARK
    }

    fun normalizeSpaces(s: String): String =
        s.replace('\n', ' ').replace(SPACES, " ").replace(EMPHASIS, "$1").replace("­", "").trim()

    fun dropPageNoise(lines: List<String>): List<String> =
        lines.map { it.trimEnd() }.filterNot { PAGE_NUMBER.matches(it) }

    private fun endsSentence(line: String): Boolean {
        val t = line.trimEnd().trimEnd('"', '\'', '”', '’', ')', ']', '*', '_')
        return t.isEmpty() || t.last() in ".!?:;…—"
    }

    /**
     * Rebuilds paragraphs from hard-wrapped lines: blank lines always break; otherwise a line is
     * joined to the next unless it ends a sentence and the next line looks like a new start.
     * Words hyphenated across lines are re-joined.
     */
    fun paragraphsFromLines(lines: List<String>): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        fun flush() {
            val t = normalizeSpaces(sb.toString())
            if (t.isNotEmpty() && t.any { it.isLetterOrDigit() }) out += t
            else if (isSceneBreak(t)) addSceneBreak(out)
            sb.setLength(0)
        }
        val trimmed = lines.map { it.trim() }
        // Typical wrapped-line length: lines much shorter than this that end a sentence end a paragraph.
        val lengths = trimmed.filter { it.length > 20 }.map { it.length }.sorted()
        val typical = if (lengths.isEmpty()) 0 else lengths[lengths.size * 3 / 4]
        for (i in trimmed.indices) {
            val line = trimmed[i]
            if (line.isEmpty()) {
                flush(); continue
            }
            if (sb.isNotEmpty()) {
                val prev = sb.toString()
                if (prev.endsWith("-") && prev.length > 1 && prev[prev.length - 2].isLetter() && line.first().isLowerCase()) {
                    sb.setLength(sb.length - 1) // de-hyphenate
                } else {
                    sb.append(' ')
                }
            }
            sb.append(line)
            val next = trimmed.getOrNull(i + 1).orEmpty()
            val shortLine = typical > 0 && line.length < typical * 0.7
            val oneParagraphPerLine = typical == 0 || typical > 200
            if (endsSentence(line) && (shortLine || oneParagraphPerLine) &&
                (next.isEmpty() || next.first().isUpperCase() || !next.first().isLetter())
            ) {
                flush()
            }
        }
        flush()
        return out
    }
}
