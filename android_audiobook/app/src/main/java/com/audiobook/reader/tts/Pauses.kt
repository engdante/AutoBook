package com.audiobook.reader.tts

import com.audiobook.reader.book.Segment
import kotlin.math.abs

/**
 * Silence between spoken segments, as a narrator would leave it: longer after a question than
 * after a comma, after a paragraph than after a sentence, and longest after headings, scene breaks
 * and chapters. The models' own leading/trailing silence varies from clip to clip, so it is trimmed
 * first ([trim]) and these pauses are then the whole gap.
 */
object Pauses {
    private const val THRESHOLD = 0.004f   // about -48 dBFS
    private const val KEEP_HEAD_MS = 15     // margin kept before the first sound (soft consonants)
    private const val KEEP_TAIL_MS = 60     // and after the last one (breath / decay)

    /** Milliseconds of silence after [seg], at normal speed. [isHeading] marks a chapter or section title. */
    fun afterMs(seg: Segment, isHeading: Boolean): Int = when {
        seg.endsChapter -> 2000
        isHeading -> 1300
        seg.breakAfter -> 1600
        seg.endsParagraph -> 750
        else -> byPunctuation(seg.text)
    }

    private fun byPunctuation(text: String): Int {
        val t = text.trimEnd().trimEnd('"', '\'', '”', '’', ')', ']', '»', '*', '_')
        return when {
            t.endsWith("...") || t.endsWith('…') -> 550
            t.endsWith('?') || t.endsWith('!') -> 450
            t.endsWith('.') -> 380
            t.endsWith(':') -> 320
            t.endsWith(';') -> 280
            t.endsWith('—') || t.endsWith('–') || t.endsWith('-') -> 200
            t.endsWith(',') -> 180
            else -> 120 // an over-long sentence split at a space
        }
    }

    /** A chapter's first segment that looks like its title: short and without closing punctuation. */
    fun isHeading(seg: Segment, firstOfChapter: Boolean): Boolean {
        if (!firstOfChapter || !seg.endsParagraph) return false
        val t = seg.text.trim()
        return t.length <= 80 && t.lastOrNull()?.let { it.isLetterOrDigit() || it == ')' } == true
    }

    /** Removes silence at both ends of a clip, keeping a short margin. */
    fun trim(pcm: FloatArray, sampleRate: Int): FloatArray {
        if (pcm.isEmpty()) return pcm
        var first = 0
        while (first < pcm.size && abs(pcm[first]) < THRESHOLD) first++
        if (first == pcm.size) return FloatArray(0)
        var last = pcm.size - 1
        while (last > first && abs(pcm[last]) < THRESHOLD) last--
        val from = (first - sampleRate * KEEP_HEAD_MS / 1000).coerceAtLeast(0)
        val to = (last + 1 + sampleRate * KEEP_TAIL_MS / 1000).coerceAtMost(pcm.size)
        if (from == 0 && to == pcm.size) return pcm
        val out = pcm.copyOfRange(from, to)
        // 5 ms fades so a cut inside low-level noise never clicks.
        val fade = minOf(sampleRate / 200, out.size / 2)
        for (i in 0 until fade) {
            val g = i.toFloat() / fade
            out[i] *= g
            out[out.size - 1 - i] *= g
        }
        return out
    }
}
