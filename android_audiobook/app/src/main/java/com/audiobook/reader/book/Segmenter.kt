package com.audiobook.reader.book

import app.ownapps.speech.*

import android.icu.text.BreakIterator
import android.icu.util.ULocale

/** Splits a paragraph into sentence-sized pieces that the TTS model handles well. */
object Segmenter {
    private const val MIN_LEN = 30
    private const val MAX_LEN = 280

    // "ss=standard" makes ICU skip common abbreviations such as "Mr." and "e.g.".
    private val locale = ULocale("en_US@ss=standard")

    fun split(paragraph: String): List<String> {
        val text = paragraph.trim()
        if (text.isEmpty() || !text.any { it.isLetterOrDigit() }) return emptyList()

        val it = BreakIterator.getSentenceInstance(locale)
        it.setText(text)
        val sentences = ArrayList<String>()
        var start = it.first()
        var end = it.next()
        while (end != BreakIterator.DONE) {
            val s = text.substring(start, end).trim()
            if (s.isNotEmpty()) sentences += s
            start = end
            end = it.next()
        }

        // Join very short sentences ("Yes." "No!") to the next one so the voice flows.
        val merged = ArrayList<String>()
        var pending = ""
        for (s in sentences) {
            pending = if (pending.isEmpty()) s else "$pending $s"
            if (pending.length >= MIN_LEN) {
                merged += pending
                pending = ""
            }
        }
        if (pending.isNotEmpty()) {
            if (merged.isNotEmpty() && merged.last().length + pending.length < MAX_LEN) {
                merged[merged.lastIndex] = merged.last() + " " + pending
            } else {
                merged += pending
            }
        }

        return merged.flatMap { splitLong(it) }.filter { s -> s.any { c -> c.isLetterOrDigit() } }
    }

    /** Breaks an over-long sentence at the punctuation mark closest to its middle. */
    private fun splitLong(s: String): List<String> {
        if (s.length <= MAX_LEN) return listOf(s)
        val mid = s.length / 2
        var best = -1
        for (marks in listOf(";:", ",", " ")) {
            var bestDist = Int.MAX_VALUE
            for (i in 20 until s.length - 20) {
                if (s[i] in marks && (marks == " " || (i + 1 < s.length && s[i + 1] == ' '))) {
                    val d = kotlin.math.abs(i - mid)
                    if (d < bestDist) {
                        bestDist = d
                        best = i
                    }
                }
            }
            if (best > 0 && bestDist < s.length / 3) break
        }
        if (best <= 0) return s.chunked(MAX_LEN)
        val a = s.substring(0, best + 1).trim()
        val b = s.substring(best + 1).trim()
        return splitLong(a) + splitLong(b)
    }
}
