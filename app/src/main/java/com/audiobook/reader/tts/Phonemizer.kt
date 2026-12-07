package com.audiobook.reader.tts

import android.content.Context
import android.util.Log
import com.github.csukuangfj.piper.phonemize.piperPhonemizeInitialize
import com.github.csukuangfj.piper.phonemize.piperPhonemizeText
import java.io.File

/** espeak-ng through piper-phonemize. espeak keeps global state, so every call is serialised. */
object Espeak {
    private val lock = Any()
    @Volatile private var ready = false

    fun init(context: Context) = synchronized(lock) {
        if (!ready) {
            Log.i("Espeak", "init: " + piperPhonemizeInitialize(context.applicationContext))
            ready = true
        }
    }

    /** IPA with stress marks, sentences joined by spaces. */
    fun ipa(text: String, lang: String): String = synchronized(lock) {
        val r = piperPhonemizeText(text, lang) ?: return ""
        try {
            (0 until r.numSentences).joinToString(" ") { r.getPhonemesAsString(it) }
        } finally {
            r.close()
        }
    }

    /** Raw codepoints per sentence (the plain-espeak front end, used when no lexicon is available). */
    fun codepoints(text: String, lang: String): Array<IntArray> = synchronized(lock) {
        val r = piperPhonemizeText(text, lang) ?: return emptyArray()
        try {
            Array(r.numSentences) { r.getPhonemes(it) }.filter { it.isNotEmpty() }.toTypedArray()
        } finally {
            r.close()
        }
    }
}

/**
 * English grapheme-to-phoneme conversion in the style of misaki, the G2P Kokoro v1.0 was trained with:
 * a pronunciation lexicon first (with -s/-ed/-ing rules and context rules for "the", "a", "to"),
 * and espeak-ng only for unknown words, its IPA mapped to misaki's symbols (A I O Q W Y ʤ ʧ ᵊ …).
 */
class MisakiG2P(lexicon: File, private val british: Boolean) {
    private val lex: HashMap<String, String> = HashMap(400_000)
    private val cache = HashMap<String, String>()
    private val lang = if (british) "en" else "en-us" // the espeak-ng voice file "en" is British English

    init {
        val t0 = System.currentTimeMillis()
        lexicon.bufferedReader().useLines { lines ->
            for (line in lines) {
                val sp = line.indexOf(' ')
                if (sp <= 0) continue
                val word = line.substring(0, sp)
                if (word !in lex) lex[word] = line.substring(sp + 1).replace(" ", "")
            }
        }
        Log.i("MisakiG2P", "${lexicon.name}: ${lex.size} words in ${System.currentTimeMillis() - t0} ms")
    }

    // ---------------------------------------------------------------- suffix rules (misaki en.py)

    private fun plural(st: String) = when {
        st.last() in "ptkfθ" -> st + "s"
        st.last() in "szʃʒʧʤ" -> st + (if (british) "ɪ" else "ᵻ") + "z"
        else -> st + "z"
    }

    private fun past(st: String) = when {
        st.last() in "pkfθʃsʧ" -> st + "t"
        st.last() == 'd' -> st + (if (british) "ɪ" else "ᵻ") + "d"
        st.last() != 't' -> st + "d"
        british || st.length < 2 -> st + "ɪd"
        st[st.length - 2] in US_TAUS -> st.dropLast(1) + "ɾᵻd"
        else -> st + "ᵻd"
    }

    private fun gerund(st: String) =
        if (!british && st.length > 1 && st.last() == 't' && st[st.length - 2] in US_TAUS) st.dropLast(1) + "ɾɪŋ" else st + "ɪŋ"

    private fun lookup(word: String): String? {
        val w = word.lowercase().replace('’', '\'')
        lex[w]?.let { return it }
        if (w.length >= 3 && w.endsWith("s")) {
            if (!w.endsWith("ss")) lex[w.dropLast(1)]?.let { return plural(it) }
            if (w.endsWith("'s") || (w.length > 4 && w.endsWith("es") && !w.endsWith("ies"))) lex[w.dropLast(2)]?.let { return plural(it) }
            if (w.length > 4 && w.endsWith("ies")) lex[w.dropLast(3) + "y"]?.let { return plural(it) }
        }
        if (w.length >= 4 && w.endsWith("d")) {
            if (!w.endsWith("dd")) lex[w.dropLast(1)]?.let { return past(it) }
            if (w.length > 4 && w.endsWith("ed") && !w.endsWith("eed")) lex[w.dropLast(2)]?.let { return past(it) }
        }
        if (w.length >= 5 && w.endsWith("ing")) {
            val stem = w.dropLast(3)
            if (w.length > 5) lex[stem]?.let { return gerund(it) }
            lex[stem + "e"]?.let { return gerund(it) }
            if (w.length > 5 && DOUBLED.containsMatchIn(w)) lex[w.dropLast(4)]?.let { return gerund(it) }
        }
        return null
    }

    /** espeak for words the lexicon does not know, converted to Kokoro's symbol set. */
    private fun fallback(word: String): String {
        cache[word]?.let { return it }
        val raw = Espeak.ipa(word, lang)
        var ps = raw.trim()
        for ((a, b) in E2M) ps = ps.replace(a, b)
        ps = SYLLABIC.replace(ps) { "ᵊ" + it.groupValues[1] }.replace("̩", "")
        ps = if (british) {
            ps.replace("eə", "ɛː").replace("iə", "ɪə").replace("əʊ", "Q")
        } else {
            ps.replace("oʊ", "O").replace("ɜːɹ", "ɜɹ").replace("ɜː", "ɜɹ").replace("ɪə", "iə").replace("ː", "")
        }
        ps = ps.replace('o', 'ɔ').replace(WHITESPACE_NOT_SPACE, "")
        if (cache.size > 20_000) cache.clear()
        cache[word] = ps
        return ps
    }

    private class Word(var ps: String?, val punct: Boolean, val text: String)

    /** Phoneme string for one sentence: words separated by spaces, punctuation attached. */
    operator fun invoke(text: String): String = synchronized(this) {
        val words = ArrayList<Word>()
        val tokens = TOKEN.findAll(text.replace("--", "—")).map { it.value }.toList()
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i]
            val c = t[0]
            when {
                t.length == 4 && t.all { it.isDigit() } && t.toInt() in 1100..2099 ->
                    year(t.toInt()).split(' ', '-').forEach { w -> words += Word(lookup(w) ?: fallback(w), false, w) }
                t.all { it.isDigit() } && t.length <= 6 ->
                    cardinal(t.toInt()).split(' ', '-').forEach { w -> words += Word(lookup(w) ?: fallback(w), false, w) }
                c.isDigit() || c in "$£€" -> words += Word(fallback(t), false, t)
                c.isLetter() -> {
                    val lw = t.lowercase()
                    val abbr = ABBREVIATIONS[lw]
                    val roman = if (words.lastOrNull()?.text?.lowercase() in NUMBERED) romanValue(t) else 0
                    if (roman > 0) {
                        cardinal(roman).split(' ', '-').forEach { w -> words += Word(lookup(w) ?: fallback(w), false, w) }
                    } else if (abbr != null && tokens.getOrNull(i + 1) == ".") {
                        abbr.split(' ').forEach { w -> words += Word(lookup(w) ?: fallback(w), false, w) }
                        i++ // the period belongs to the abbreviation
                    } else {
                        words += Word(null, false, t)
                    }
                }
                else -> when (t) {
                    "-" -> {}
                    "–" -> words += Word("—", true, t)
                    else -> words += Word(t, true, t)
                }
            }
            i++
        }
        // Content words first, so function words can look at the next word's first sound.
        for (w in words) {
            if (w.ps == null && w.text.lowercase() !in FUNCTION_WORDS) w.ps = lookup(w.text) ?: fallback(w.text)
        }
        for ((idx, w) in words.withIndex()) {
            if (w.ps != null) continue
            val next = words.subList(idx + 1, words.size).firstOrNull { !it.punct }?.let { it.ps ?: it.text }
            val nextVowel: Boolean? = next?.trimStart('ˈ', 'ˌ')?.firstOrNull()?.let { it in VOWELS }
            w.ps = when (w.text.lowercase()) {
                "the" -> if (nextVowel == true) "ði" else "ðə"
                "a" -> "ɐ"
                "an" -> "ɐn"
                "to" -> when (nextVowel) { null -> lex["to"] ?: "tu"; true -> "tʊ"; false -> "tə" }
                "i" -> "ˌI"
                else -> lookup(w.text) ?: fallback(w.text)
            }
        }
        val sb = StringBuilder()
        for (w in words) {
            val ps = w.ps ?: continue
            if (ps.isEmpty()) continue
            if (w.punct) {
                if (ps == "“" || ps == "(") {
                    if (sb.isNotEmpty()) sb.append(' ')
                    sb.append(ps)
                } else {
                    sb.append(ps)
                }
            } else {
                if (sb.isNotEmpty() && sb.last() != '“' && sb.last() != '(') sb.append(' ')
                sb.append(ps)
            }
        }
        return sb.toString().trim()
    }

    companion object {
        private val VOWELS = "AIOQWYaiuæɑɒɔəɛɜɪʊʌᵻ".toSet()
        private val US_TAUS = "AIOWYiuæɑəɛɪɹʊʌ".toSet()
        private val FUNCTION_WORDS = setOf("the", "a", "an", "to", "i")
        private val DOUBLED = Regex("""([bcdgklmnprstvxz])\1ing$|cking$""")
        private val SYLLABIC = Regex("""(\S)̩""")
        private val WHITESPACE_NOT_SPACE = Regex("""[^\S ]""")
        private val TOKEN = Regex(
            """[$£€]?\d+(?:[.,]\d+)*(?:st|nd|rd|th|s|%)?|\p{L}+(?:['’]\p{L}+)*|[.,!?;:…—–\-"“”()]"""
        )
        private val E2M: List<Pair<String, String>> = listOf(
            "ʔˌn̩" to "ʔn", "ʔn̩" to "ʔn", "aɪ" to "I", "aʊ" to "W", "dʒ" to "ʤ", "eɪ" to "A", "e" to "A",
            "tʃ" to "ʧ", "ɔɪ" to "Y", "ʲo" to "jo", "ʲə" to "jə", "ʲ" to "", "ɚ" to "əɹ", "r" to "ɹ",
            "x" to "k", "ç" to "k", "ɐ" to "ə", "ɬ" to "l", "̃" to "",
        ).sortedByDescending { it.first.length }
        private val ABBREVIATIONS = mapOf(
            "mr" to "mister", "mrs" to "missus", "ms" to "miz", "dr" to "doctor", "st" to "saint",
            "prof" to "professor", "jr" to "junior", "sr" to "senior", "vs" to "versus", "capt" to "captain",
            "col" to "colonel", "gen" to "general", "lt" to "lieutenant", "sgt" to "sergeant", "rev" to "reverend",
        )
        private val ONES = ("zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen " +
            "fifteen sixteen seventeen eighteen nineteen").split(' ')
        private val TENS = "_ _ twenty thirty forty fifty sixty seventy eighty ninety".split(' ')

        private fun two(n: Int) = if (n < 20) ONES[n] else TENS[n / 10] + if (n % 10 == 0) "" else "-" + ONES[n % 10]

        private val NUMBERED = setOf(
            "chapter", "book", "part", "volume", "vol", "act", "scene", "section", "canto", "stave", "letter", "adventure",
        )
        private val ROMAN = Regex("""^(?=[MDCLXVI])M{0,3}(CM|CD|D?C{0,3})(XC|XL|L?X{0,3})(IX|IV|V?I{0,3})$""")

        /** "XIV" -> 14, or 0 when the word is not an upper-case Roman numeral. */
        fun romanValue(s: String): Int {
            if (!ROMAN.matches(s)) return 0
            val v = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100, 'D' to 500, 'M' to 1000)
            var total = 0
            for (k in s.indices) {
                val cur = v.getValue(s[k]); val nxt = if (k + 1 < s.length) v.getValue(s[k + 1]) else 0
                total += if (cur < nxt) -cur else cur
            }
            return total
        }

        /** 0..999999 in words, e.g. 342 -> "three hundred forty-two". */
        fun cardinal(n: Int): String {
            if (n >= 1000) return cardinal(n / 1000) + " thousand" + if (n % 1000 == 0) "" else " " + cardinal(n % 1000)
            if (n >= 100) return ONES[n / 100] + " hundred" + if (n % 100 == 0) "" else " " + two(n % 100)
            return two(n)
        }

        /** 1888 -> "eighteen eighty-eight", 1905 -> "nineteen oh five", 2004 -> "two thousand four". */
        fun year(n: Int): String {
            val hi = n / 100
            val lo = n % 100
            if (n >= 2000 && n % 1000 < 10) return "two thousand" + if (n % 10 == 0) "" else " " + ONES[n % 10]
            if (lo == 0) return two(hi) + " hundred"
            return two(hi) + " " + if (lo < 10) "oh " + ONES[lo] else two(lo)
        }
    }
}

/** Lexicons are large (~180k words), so each is loaded once and shared by the player and the exporter. */
object Lexicons {
    private val loaded = HashMap<String, MisakiG2P>()

    fun get(dir: File, british: Boolean): MisakiG2P? = synchronized(this) {
        val f = File(dir, if (british) "lexicon-gb-en.txt" else "lexicon-us-en.txt")
        if (!f.isFile) return null
        loaded.getOrPut(f.absolutePath) { MisakiG2P(f, british) }
    }
}
